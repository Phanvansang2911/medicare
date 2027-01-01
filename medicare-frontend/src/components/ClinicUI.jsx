import { useEffect, useId, useRef } from 'react';

export function PageSkeleton({ label = 'Đang tải trang…', compact = false }) {
    return (
        <div className={`mc-skeleton${compact ? ' mc-skeleton--compact' : ''}`} role="status">
            <span className="sr-only">{label}</span>
            <div aria-hidden="true"><i /><i /><i /></div>
        </div>
    );
}

export function ClinicNotice({ children, tone = 'neutral' }) {
    return <div className={`mc-notice mc-notice--${tone}`} role={tone === 'error' ? 'alert' : 'status'}>{children}</div>;
}

export function ClinicEmptyState({ title, children }) {
    return <div className="mc-empty"><p className="mc-empty-title">{title}</p>{children && <div>{children}</div>}</div>;
}

const statusPresentation = {
    PENDING_PAYMENT: ['Chờ thanh toán', 'warning'], PENDING: ['Chờ xác nhận', 'warning'],
    CONFIRMED: ['Đã xác nhận', 'info'], ARRIVED: ['Đã đến', 'info'], COMPLETED: ['Hoàn thành', 'success'],
    CANCELLED: ['Đã hủy', 'danger'], REJECTED: ['Bị từ chối', 'danger'], EXPIRED: ['Hết hạn', 'neutral'],
    NO_SHOW: ['Vắng mặt', 'neutral'], WAITING: ['Đang chờ', 'warning'], CALLED: ['Đã gọi', 'info'],
    SERVING: ['Đang khám', 'info'], DONE: ['Đã hoàn thành', 'success'], IN_PROGRESS: ['Đang khám', 'info'],
    SKIPPED: ['Bỏ lượt', 'neutral'], ACTIVE: ['Hoạt động', 'success'], INACTIVE: ['Đã khóa', 'danger'],
};

export function StatusBadge({ status, label }) {
    const [text, tone] = statusPresentation[status] ?? [status ?? '—', 'neutral'];
    return <span className={`mc-badge mc-badge--${tone}`}>{label ?? text}</span>;
}

export function ClinicDialog({ title, children, onClose, busy = false }) {
    const dialog = useRef(null);
    const titleId = useId();

    useEffect(() => {
        const element = dialog.current;
        const opener = document.activeElement;
        element.showModal();
        return () => {
            element.close();
            if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
        };
    }, []);

    return (
        <dialog ref={dialog} aria-labelledby={titleId} className="mc-dialog"
            onCancel={event => { event.preventDefault(); if (!busy) onClose(); }}>
            <header>
                <h2 id={titleId}>{title}</h2>
                <button type="button" className="mc-button mc-button--secondary" onClick={onClose} disabled={busy} aria-label="Đóng hộp thoại">Đóng</button>
            </header>
            {children}
        </dialog>
    );
}

export function ConfirmDialog({ title, description, error, busy, onClose, onConfirm,
    reasonLabel, confirmLabel = 'Xác nhận', danger = false }) {
    const reasonId = useId();
    return (
        <ClinicDialog title={title} onClose={onClose} busy={busy}>
            <p>{description}</p>
            {error && <ClinicNotice tone="error">{error}</ClinicNotice>}
            <form onSubmit={event => {
                event.preventDefault();
                if (busy) return;
                const field = event.currentTarget.elements.namedItem('reason');
                const reason = field?.value.trim();
                if (field && !reason) {
                    field.setCustomValidity('Vui lòng nhập lý do.');
                    field.reportValidity();
                    return;
                }
                onConfirm(reason);
            }}>
                {reasonLabel && <><label className="font-semibold" htmlFor={reasonId}>{reasonLabel}</label>
                    <textarea name="reason" id={reasonId} rows={3} required disabled={busy}
                        onInput={event => event.currentTarget.setCustomValidity('')} /></>}
                <div className="flex flex-wrap justify-end gap-3">
                    <button type="button" className="mc-button mc-button--secondary" disabled={busy} onClick={onClose}>Quay lại</button>
                    <button type="submit" className={`mc-button${danger ? ' mc-button--danger' : ''}`} disabled={busy}>{busy ? 'Đang xử lý…' : confirmLabel}</button>
                </div>
            </form>
        </ClinicDialog>
    );
}

export function CancellationDialog(props) {
    return <ConfirmDialog {...props} reasonLabel="Lý do hủy" confirmLabel="Xác nhận hủy" danger />;
}
