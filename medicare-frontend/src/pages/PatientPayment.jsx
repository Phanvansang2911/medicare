import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate, useParams } from 'react-router-dom';
import axios from '../api/axiosClient';
import { CancellationDialog, ClinicNotice, PageSkeleton, StatusBadge } from '../components/ClinicUI';
import { attemptLabels, checkoutDestination, depositLabels, money, paymentLogin, paymentPath, refundLabels, requestError, returnKey, sessionOwner } from '../utils/deposit';

const delays = [1000, 2000, 4000, 8000, 12000];
const icons = {
    reference: 'M7 3 5 21M17 3l-2 18M3 9h18M2 15h18',
    doctor: 'M20 21v-2a6 6 0 0 0-6-6h-4a6 6 0 0 0-6 6v2m12-14a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z',
    date: 'M8 3v4m8-4v4M4 10h16M6 5h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Z',
    clock: 'M12 7v5l3 2m6-2a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z',
    status: 'M4 6h16M4 12h12M4 18h8',
    card: 'M3 9h18M7 15h4M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Z',
};

function PaymentIcon({ name }) {
    return <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d={icons[name]} /></svg>;
}

function PaymentField({ icon, label, children }) {
    return <div className="mc-payment-field"><dt><PaymentIcon name={icon} />{label}</dt><dd>{children}</dd></div>;
}

export function PaymentReturn() {
    let id;
    try {
        const pending = JSON.parse(sessionStorage.getItem(returnKey));
        if (pending?.owner && pending.owner === sessionOwner()
            && /^[1-9]\d*$/.test(String(pending.id))) id = pending.id;
    } catch { /* History remains available without checkout context. */ }
    return <Navigate replace to={id ? paymentPath(id) : '/patient/history'} state={id ? { verifying: true } : undefined} />;
}

export default function PatientPayment() {
    const { id } = useParams();
    const location = useLocation();
    const navigate = useNavigate();
    const [snapshot, setSnapshot] = useState(null);
    const [error, setError] = useState('');
    const [actionError, setActionError] = useState('');
    const [gatewayUnavailable, setGatewayUnavailable] = useState(false);
    const [seconds, setSeconds] = useState(null);
    const [generation, refresh] = useState(0);
    const [busy, setBusy] = useState(null);
    const [rechecking, setRechecking] = useState(false);
    const [cancelId, setCancelId] = useState(null);
    const [verifying, setVerifying] = useState(Boolean(location.state?.verifying));
    const lock = useRef(false);
    const token = localStorage.getItem('token');

    useEffect(() => {
        const controller = new AbortController();
        let timer;
        let poll = 0;
        async function read() {
            try {
                const { data } = await axios.get(`/appointments/${id}/deposit`, { signal: controller.signal, timeout: 12000 });
                if (controller.signal.aborted || token !== localStorage.getItem('token')) return;
                setSnapshot({ data, sampled: performance.now(), id, token });
                setError('');
                if (data.depositStatus === 'PENDING' && data.appointmentStatus === 'PENDING_PAYMENT'
                    && data.attemptStatus === 'PENDING' && poll < delays.length) {
                    setVerifying(true);
                    timer = setTimeout(read, delays[poll++]);
                } else setVerifying(false);
            } catch (error) {
                if (controller.signal.aborted || token !== localStorage.getItem('token')) return;
                setSnapshot(null);
                setVerifying(false);
                if ([401, 403].includes(error.response?.status)) navigate(paymentLogin(id), { replace: true });
                else setError(requestError(error, 'Không thể tải thông tin thanh toán. Vui lòng thử lại.'));
            } finally {
                if (!controller.signal.aborted) setRechecking(false);
            }
        }
        read();
        function sessionChanged() {
            if (token !== localStorage.getItem('token')) navigate('/patient/history', { replace: true });
        }
        window.addEventListener('storage', sessionChanged);
        return () => {
            controller.abort();
            clearTimeout(timer);
            window.removeEventListener('storage', sessionChanged);
        };
    }, [id, token, generation, navigate]);

    useEffect(() => {
        if (!snapshot || snapshot.data.appointmentStatus !== 'PENDING_PAYMENT') return;
        const left = Date.parse(snapshot.data.holdExpiresAt) - Date.parse(snapshot.data.serverTime);
        if (!Number.isFinite(left)) return;
        function update() {
            const remaining = Math.max(0, Math.ceil((left - (performance.now() - snapshot.sampled)) / 1000));
            setSeconds(remaining);
            return remaining;
        }
        if (update() === 0) return;
        const timer = setInterval(() => {
            if (update() === 0) {
                clearInterval(timer);
                refresh(n => n + 1);
            }
        }, 250);
        return () => clearInterval(timer);
    }, [snapshot]);

    const detail = snapshot?.id === id && snapshot.token === token ? snapshot.data : null;
    async function act(reason = null) {
        if (lock.current) return;
        lock.current = true;
        setBusy(reason ? 'cancel' : 'checkout');
        setActionError('');
        try {
            if (reason) {
                await axios.patch(`/appointments/${id}/cancel`, { reason }, { timeout: 12000 });
                setCancelId(null);
                refresh(n => n + 1);
                return;
            }
            const { data } = await axios.post(`/appointments/${id}/deposit/checkout`, null, { timeout: 12000 });
            if (token !== localStorage.getItem('token')) return;
            const url = checkoutDestination(data.checkoutUrl);
            if (!url) throw new Error('Invalid checkout destination');
            sessionStorage.setItem(returnKey, JSON.stringify({ id, owner: sessionOwner() }));
            window.location.assign(url);
        } catch (error) {
            if ([401, 403].includes(error.response?.status)) navigate(paymentLogin(id), { replace: true });
            else if (!reason && error.response?.data?.code === 'PAYMENT_UNAVAILABLE') setGatewayUnavailable(true);
            else setActionError(requestError(error, 'Không thể thực hiện thao tác. Vui lòng thử lại.'));
            if (error.response?.status === 409) refresh(n => n + 1);
        } finally {
            lock.current = false;
            setBusy(null);
        }
    }

    const isPaid = detail?.depositStatus === 'PAID';
    const active = detail?.appointmentStatus === 'PENDING_PAYMENT' && detail.depositStatus === 'PENDING';
    const canCancel = active && detail.actions?.cancel && seconds > 0;
    const canPay = active && seconds > 0 && !verifying && !gatewayUnavailable;
    const failed = active && detail?.attemptStatus === 'FAILED';
    const urgent = active && seconds > 0 && seconds <= 60;
    const status = isPaid ? 'Thanh toán thành công' : active && gatewayUnavailable ? 'VNPAY chưa sẵn sàng'
        : verifying ? 'Đang xác minh' : failed ? 'Thanh toán thất bại' : depositLabels[detail?.depositStatus];
    const tone = isPaid ? 'success' : failed || gatewayUnavailable ? 'danger' : active ? 'warning' : 'neutral';
    const recheck = () => {
        setRechecking(true);
        setError('');
        setActionError('');
        setGatewayUnavailable(false);
        refresh(n => n + 1);
    };
    return <section className="mc-payment mc-premium-page mx-auto max-w-5xl px-4 sm:px-6">
        <Link to="/patient/history" className="font-semibold text-blue-700">← Lịch sử khám</Link>
        <h1 className="mc-payment-title">Thanh toán đặt cọc</h1>
        {verifying && <ClinicNotice>Đang xác minh thanh toán với hệ thống.</ClinicNotice>}
        {error && <ClinicNotice tone="error">{error}</ClinicNotice>}
        {!detail ? <div className="mc-payment-panel mt-4">
            {!error && <PageSkeleton compact label="Đang tải khoản cọc…" />}
            <button className="mc-button mc-button--secondary" disabled={rechecking} onClick={recheck}>Kiểm tra lại</button>
        </div> : <div className="mc-payment-layout">
            <section className="mc-panel" aria-labelledby="mc-payment-appointment">
                <h2 id="mc-payment-appointment" className="mc-payment-subtitle">Thông tin lịch khám</h2>
                <dl className="mc-payment-details">
                    <PaymentField icon="reference" label="Mã lịch khám">#{detail.appointmentId ?? id}</PaymentField>
                    <PaymentField icon="doctor" label="Bác sĩ">{detail.doctorName || '—'}</PaymentField>
                    <PaymentField icon="date" label="Ngày khám">{detail.slotDate?.split('-').reverse().join('/') || '—'}</PaymentField>
                    <PaymentField icon="clock" label="Khung giờ">{detail.startTime && detail.endTime ? `${detail.startTime.slice(0, 5)}–${detail.endTime.slice(0, 5)}` : '—'}</PaymentField>
                    <PaymentField icon="status" label="Trạng thái lịch"><StatusBadge status={detail.appointmentStatus} /></PaymentField>
                </dl>
            </section>
            <section className="mc-payment-panel mc-payment-summary" aria-labelledby="mc-payment-amount">
                <h2 id="mc-payment-amount" className="mc-payment-subtitle">Khoản cọc</h2>
                <p className="mc-payment-amount">{money(detail.amountVnd, detail.currency)}</p>
                <p className={`mc-badge mc-badge--${tone}`}>{status || 'Chưa có trạng thái'}</p>
                {isPaid && <ClinicNotice tone="success">Đã ghi nhận đặt cọc.{detail.appointmentStatus === 'PENDING' && ' Lịch khám cần bác sĩ xác nhận.'}</ClinicNotice>}
                {gatewayUnavailable && active && <ClinicNotice tone="error">Cổng thanh toán hiện không khả dụng. Hãy kiểm tra lại trạng thái trước khi thử tiếp.</ClinicNotice>}
                {actionError && !(canCancel && cancelId === id) && <ClinicNotice tone="error">{actionError}</ClinicNotice>}
                {active && <div className={`mc-payment-countdown${urgent ? ' mc-payment-countdown--urgent' : ''}`}>
                    <PaymentIcon name="clock" />
                    <div>{seconds > 0 ? <>
                        <p>Thời gian giữ chỗ còn</p>
                        <time className="mc-payment-time">{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</time>
                        {urgent && <p role="status">Sắp hết thời gian giữ chỗ.</p>}
                    </> : <p>Đang kiểm tra thời hạn giữ chỗ.</p>}</div>
                </div>}
                {!active && !isPaid && detail.attemptStatus && <p className="text-sm text-slate-600">{attemptLabels[detail.attemptStatus]}</p>}
                {detail.refunds?.map(refund => <p key={refund.id} className="text-sm"><strong>{refundLabels[refund.status]}:</strong> {money(refund.amountVnd, detail.currency)}</p>)}
                <div className="mc-payment-actions">
                    {active && <button className="mc-button mc-payment-pay" disabled={!canPay || Boolean(busy) || rechecking} onClick={() => act()}>
                        <PaymentIcon name="card" />{busy === 'checkout' ? 'Đang mở VNPAY…' : failed ? 'Thử thanh toán lại qua VNPAY' : 'Thanh toán qua VNPAY'}
                    </button>}
                    <div className="mc-payment-secondary">
                        <button className="mc-button mc-button--secondary" disabled={Boolean(busy) || rechecking} onClick={recheck}>{rechecking ? 'Đang kiểm tra…' : 'Kiểm tra lại'}</button>
                        {canCancel && <button className="mc-button mc-payment-cancel" disabled={Boolean(busy) || rechecking} onClick={() => { setActionError(''); setCancelId(id); }}>Hủy giữ chỗ</button>}
                    </div>
                </div>
            </section>
        </div>}
        {canCancel && cancelId === id && <CancellationDialog title="Hủy giữ chỗ" description="Khung giờ này sẽ được giải phóng sau khi hủy."
            busy={Boolean(busy)} error={actionError} onClose={() => setCancelId(null)} onConfirm={act} />}
    </section>;
}
