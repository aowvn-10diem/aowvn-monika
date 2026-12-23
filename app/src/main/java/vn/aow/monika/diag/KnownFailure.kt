package vn.aow.monika.diag

/**
 * Lỗi tự biết mình là chuyện thường hay lỗi thật, để [Diagnostics.opFail] quyết định có lập báo cáo `op-fail` hay
 * không mà mã chung ở `src/main` không cần biết lớp lỗi riêng của từng bản (vd. lỗi cài module lõi của bản Google Play).
 */
interface KnownFailure {
    /** true = chuyện thường của người chơi (hủy, mất mạng, hết chỗ trống…): chỉ ghi vệt, không lập báo cáo. */
    val expected: Boolean

    /** Mã gốc của thư viện (vd. mã lỗi của Google Play) ghi kèm mã lỗi trong báo cáo để lần ra nguyên nhân; null = không có. */
    val diagCode: String?
}
