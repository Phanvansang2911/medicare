export const paymentPath = id => `/patient/appointments/${id}/payment`;
export const paymentLogin = id => `/login?returnTo=${encodeURIComponent(paymentPath(id))}`;
export const money = (amount, currency) => new Intl.NumberFormat('vi-VN', {
    style: 'currency', currency
}).format(amount);
export const refundLabels = { REQUESTED: 'Chờ hoàn tiền', PROCESSING: 'Đang xử lý hoàn tiền',
    RECONCILING: 'Đang đối soát', REFUNDED: 'Đã hoàn tiền', FAILED: 'Hoàn tiền thất bại' };
export const depositLabels = { PENDING: 'Chờ thanh toán', PAID: 'Đã đặt cọc', CANCELLED: 'Đã hủy',
    EXPIRED: 'Hết hạn giữ chỗ', REVIEW_REQUIRED: 'Đang đối soát', REFUNDED: 'Đã hoàn tiền' };
export const attemptLabels = { PENDING: 'Đang xác minh thanh toán', FAILED: 'Thanh toán thất bại',
    SUCCEEDED: 'Cổng đã ghi nhận giao dịch', EXPIRED: 'Lượt thanh toán hết hạn', CANCELLED: 'Đã hủy lượt thanh toán' };
export const requestError = (error, fallback) => error.response?.data?.message || fallback;
export function checkoutDestination(value) {
    if (typeof value !== 'string') return null;
    const endpoint = value.split('?', 1)[0];
    if (endpoint !== 'https://sandbox.vnpayment.vn/paymentv2/vpcpay.html'
        && endpoint !== 'https://sandbox.vnpaytest.vn/paymentv2/vpcpay.html') return null;
    try {
        const url = new URL(value);
        if (!url.username && !url.password && !url.hash) return url.href;
    } catch { /* Invalid provider response. */ }
    return null;
}
export function sessionOwner() {
    try {
        const user = JSON.parse(localStorage.getItem('user'));
        return user?.role === 'PATIENT' ? String(user.id ?? user.email ?? '') : '';
    } catch { return ''; }
}
export const returnKey = 'medicare.vnpay.return';
export const loginDestination = value => value === '/patient/payment/return'
    || /^\/patient\/appointments\/[1-9]\d*\/payment$/.test(value || '') ? value : '/';
