package vn.rikkei.libra.ai;

/** Một cuốn sách được gợi ý, thông tin sách lấy từ CSDL. */
public record RecommendationItem(Long bookId, String title, String author, String reason) {
}
