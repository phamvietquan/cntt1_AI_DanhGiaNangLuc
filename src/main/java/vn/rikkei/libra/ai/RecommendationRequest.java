package vn.rikkei.libra.ai;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu gợi ý sách bằng ngôn ngữ tự nhiên. */
public record RecommendationRequest(
        @NotBlank(message = "query là bắt buộc")
        @Size(max = 500, message = "query tối đa 500 ký tự")
        String query,
        @Min(value = 1, message = "limit từ 1 đến 5")
        @Max(value = 5, message = "limit từ 1 đến 5")
        Integer limit
) {

    public static final int DEFAULT_LIMIT = 3;

    public int effectiveLimit() {
        return limit == null ? DEFAULT_LIMIT : limit;
    }
}
