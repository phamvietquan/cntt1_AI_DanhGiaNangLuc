package vn.rikkei.libra;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.libra.book.Book;
import vn.rikkei.libra.book.BookRepository;
import vn.rikkei.libra.loan.Loan;
import vn.rikkei.libra.loan.LoanRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LibraryBugAndLoanTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private LoanRepository loanRepository;

    @Test
    void b1SearchKeywordFindsTitleAndAuthorCaseInsensitive() throws Exception {
        mvc.perform(get("/api/books").param("keyword", "holmes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].title").value("Sherlock Holmes Toàn Tập"));

        mvc.perform(get("/api/books").param("keyword", "hawking"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[*].title", containsInAnyOrder(
                        "Lược Sử Thời Gian", "Vũ Trụ Trong Vỏ Hạt Dẻ")));
    }

    @Test
    void b2AndB3BorrowDueDatePlus14DaysAndReturnIncreasesAvailableCopies() throws Exception {
        LocalDate today = LocalDate.now();
        String expectedDueDate = today.plusDays(14).toString();

        String borrowResponse = mvc.perform(post("/api/loans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bookId": 3, "readerEmail": "test.user@example.com"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.borrowedAt").value(today.toString()))
                .andExpect(jsonPath("$.dueDate").value(expectedDueDate))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/books/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCopies").value(2));

        long loanId = new com.fasterxml.jackson.databind.ObjectMapper().readTree(borrowResponse).get("id").asLong();

        mvc.perform(post("/api/loans/{id}/return", loanId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnedAt").value(today.toString()));

        mvc.perform(get("/api/books/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCopies").value(3));
    }

    @Test
    void renewLoanHappyPathAndLimitOnThirdAttempt() throws Exception {
        LocalDate today = LocalDate.now();
        LocalDate initialDue = today.plusDays(9);

        mvc.perform(post("/api/loans/1/renew"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewCount").value(1))
                .andExpect(jsonPath("$.dueDate").value(initialDue.plusDays(7).toString()));

        mvc.perform(post("/api/loans/1/renew"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewCount").value(2))
                .andExpect(jsonPath("$.dueDate").value(initialDue.plusDays(14).toString()));

        mvc.perform(post("/api/loans/1/renew"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("RENEW_LIMIT"));
    }

    @Test
    void renewLoanAllowsDueTodayAndRejectsNotFoundReturnedOverdue() throws Exception {
        mvc.perform(post("/api/loans/9999/renew"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/loans/3/renew"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_RETURNED"));

        mvc.perform(post("/api/loans/2/renew"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("OVERDUE"));

        Book book = bookRepository.findById(5L).orElseThrow();
        Loan dueToday = new Loan();
        dueToday.setBook(book);
        dueToday.setReaderEmail("due.today@example.com");
        dueToday.setBorrowedAt(LocalDate.now().minusDays(14));
        dueToday.setDueDate(LocalDate.now());
        dueToday.setRenewCount(0);
        dueToday = loanRepository.save(dueToday);

        mvc.perform(post("/api/loans/{id}/renew", dueToday.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.renewCount").value(1))
                .andExpect(jsonPath("$.dueDate").value(LocalDate.now().plusDays(7).toString()));
    }

    @Test
    void getReaderLoansSortingFilteringLateFeeAndErrors() throws Exception {
        // an.nguyen@example.com has loan id=2 (OVERDUE by 6 days) and loan id=1 (ACTIVE)
        mvc.perform(get("/api/readers/{email}/loans", "an.nguyen@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].status").value("OVERDUE"))
                .andExpect(jsonPath("$[0].overdueDays").value(6))
                .andExpect(jsonPath("$[0].lateFee").value(30000))
                .andExpect(jsonPath("$[1].id").value(1))
                .andExpect(jsonPath("$[1].status").value("ACTIVE"))
                .andExpect(jsonPath("$[1].overdueDays").value(0))
                .andExpect(jsonPath("$[1].lateFee").value(0));

        mvc.perform(get("/api/readers/{email}/loans", "an.nguyen@example.com")
                        .param("status", "OVERDUE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].bookTitle").value("Sherlock Holmes Toàn Tập"))
                .andExpect(jsonPath("$[0].lateFee").value(30000));

        // binh.tran@example.com has loan id=3 returned 4 days late (due -16, returned -12)
        mvc.perform(get("/api/readers/{email}/loans", "binh.tran@example.com")
                        .param("status", "RETURNED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("RETURNED"))
                .andExpect(jsonPath("$[0].overdueDays").value(4))
                .andExpect(jsonPath("$[0].lateFee").value(20000));

        // Unknown reader returns 200 empty array
        mvc.perform(get("/api/readers/{email}/loans", "nobody@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Invalid status returns 400 BAD_REQUEST
        mvc.perform(get("/api/readers/{email}/loans", "an.nguyen@example.com")
                        .param("status", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Returned early -> overdueDays = 0, lateFee = 0
        Book book = bookRepository.findById(5L).orElseThrow();
        Loan returnedEarly = new Loan();
        returnedEarly.setBook(book);
        returnedEarly.setReaderEmail("early@example.com");
        returnedEarly.setBorrowedAt(LocalDate.now().minusDays(5));
        returnedEarly.setDueDate(LocalDate.now().plusDays(9));
        returnedEarly.setReturnedAt(LocalDate.now());
        returnedEarly.setRenewCount(0);
        loanRepository.save(returnedEarly);

        mvc.perform(get("/api/readers/{email}/loans", "early@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("RETURNED"))
                .andExpect(jsonPath("$[0].overdueDays").value(0))
                .andExpect(jsonPath("$[0].lateFee").value(0));
    }
}
