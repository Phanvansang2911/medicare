const EVENT_NAME = 'medicare:toast';
function notify(message, type = 'info', title) {
    const text = String(message ?? '').trim();
    if (!text) return;
    window.dispatchEvent(
        new CustomEvent(EVENT_NAME, {
            detail: {
                id: crypto.randomUUID(),
                message: text,
                type,
                title
            }
        })
    );
}
export const toast = {
    success(message, title) {
        notify(message, 'success', title);
    },
    error(message, title) {
        notify(message, 'error', title);
    },
    warning(message, title) {
        notify(message, 'warning', title);
    },
    info(message, title) {
        notify(message, 'info', title);
    },
    auto(message) {
        const text = String(message ?? '').trim();
        if (/thất bại|không thể|không hợp lệ|lỗi|sai mật khẩu|error|failed/i.test(text)) {
            notify(text, 'error');
        } else if (/thành công|đã cập nhật|đã lưu|success/i.test(text)) {
            notify(text, 'success');
        } else {
            notify(text, 'info');
        }
    }
};
export const TOAST_EVENT = EVENT_NAME;
