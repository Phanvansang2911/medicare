import { useEffect, useRef, useState } from 'react';
import { TOAST_EVENT } from '../utils/toast';
import '../styles/toast.css';
const TITLES = {
    success: 'Thành công',
    error: 'Có lỗi xảy ra',
    warning: 'Lưu ý',
    info: 'Thông báo MediCare'
};
function ToastIcon({ type }) {
    return (
        <svg
            width="23"
            height="23"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
            aria-hidden="true"
        >
            {type === 'success' ? (
                <>
                    <circle cx="12" cy="12" r="9" />
                    <path d="m8 12 3 3 5-6" />
                </>
            ) : type === 'warning' ? (
                <>
                    <path d="M12 3 2 20h20L12 3Z" />
                    <path d="M12 9v4" />
                    <path d="M12 16h.01" />
                </>
            ) : (
                <>
                    <circle cx="12" cy="12" r="9" />
                    <path d="M12 11v5" />
                    <path d="M12 8h.01" />
                </>
            )}
        </svg>
    );
}
export default function ToastHost() {
    const [items, setItems] = useState([]);
    const timers = useRef(new Map());
    useEffect(() => {
        const activeTimers = timers.current;
        const handleToast = event => {
            const item = event.detail;
            if (!item?.id || !item.message) return;
            const duration = item.type === 'error'
                ? 6000
                : 4000;
            setItems(previous => [
                ...previous.slice(-3),
                { ...item, duration }
            ]);
            const timer = window.setTimeout(() => {
                setItems(previous =>
                    previous.filter(t => t.id !== item.id)
                );
                activeTimers.delete(item.id);
            }, duration);
            activeTimers.set(item.id, timer);
        };
        window.addEventListener(
            TOAST_EVENT,
            handleToast
        );
        return () => {
            window.removeEventListener(
                TOAST_EVENT,
                handleToast
            );
            activeTimers.forEach(timer =>
                window.clearTimeout(timer)
            );
            activeTimers.clear();
        };
    }, []);
    const dismiss = id => {
        const timer = timers.current.get(id);
        if (timer !== undefined) {
            window.clearTimeout(timer);
            timers.current.delete(id);
        }
        setItems(previous =>
            previous.filter(item => item.id !== id)
        );
    };
    return (
        <div
            className="mc-toast-stack"
            aria-label="Thông báo hệ thống"
        >
            {items.map(item => (
                <div
                    key={item.id}
                    className={`mc-toast mc-toast--${item.type}`}
                    role={item.type === 'error' ? 'alert' : 'status'}
                    style={{
                        '--mc-toast-duration': `${item.duration}ms`
                    }}
                >
                    <div className="mc-toast-icon">
                        <ToastIcon type={item.type} />
                    </div>
                    <div className="mc-toast-content">
                        <div className="mc-toast-title">
                            {item.title || TITLES[item.type]}
                        </div>
                        <div className="mc-toast-message">
                            {item.message}
                        </div>
                    </div>
                    <button
                        type="button"
                        className="mc-toast-close"
                        aria-label="Đóng thông báo"
                        onClick={() => dismiss(item.id)}
                    >
                        ×
                    </button>
                    <div className="mc-toast-progress" />
                </div>
            ))}
        </div>
    );
}
