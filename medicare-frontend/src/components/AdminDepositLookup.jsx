import { useEffect, useRef, useState } from 'react';
import axios from '../api/axiosClient';
import DepositStatus from './DepositStatus';
import { attemptLabels, money, refundLabels, requestError } from '../utils/deposit';
import { ClinicNotice, PageSkeleton } from './ClinicUI';

export default function AdminDepositLookup({ selectedDeposit }) {
    const [id, setId] = useState(() => selectedDeposit ? String(selectedDeposit.id) : '');
    const [result, setResult] = useState(null);
    const [notice, setNotice] = useState(null);
    const [submitting, setSubmitting] = useState(false);
    const [lookup, setLookup] = useState(selectedDeposit);
    const guard = useRef(false);

    useEffect(() => {
        if (!lookup) return;
        const controller = new AbortController();
        axios.get(`/admin/deposit-payments/${lookup.id}`, { signal: controller.signal, timeout: 12000 })
            .then(({ data }) => { if (!controller.signal.aborted) setResult({ lookup, data }); })
            .catch(error => { if (!controller.signal.aborted) setResult({ lookup, error: requestError(error, 'Không thể tải khoản cọc.') }); });
        return () => controller.abort();
    }, [lookup]);
    const current = lookup && result?.lookup === lookup ? result : null;
    const details = current?.data;
    const reading = Boolean(lookup && !current);
    const busy = reading || submitting;

    async function run(targetType, targetId) {
        if (guard.current || !details) return;
        guard.current = true;
        setSubmitting(true);
        setNotice(null);
        try {
            await axios.post(`/admin/deposit-payments/${details.depositId}/reconcile`, { targetType, targetId }, { timeout: 12000 });
            setNotice({ text: 'Đã xếp yêu cầu đối soát.', tone: 'success' });
        } catch (error) {
            setNotice({ text: requestError(error, 'Không thể xử lý yêu cầu.'), tone: 'error' });
        } finally {
            guard.current = false;
            setSubmitting(false);
        }
    }
    return <section className="mb-5 space-y-3 rounded-xl border border-slate-200 bg-white p-4">
        <h2 className="font-bold text-slate-900">Tra cứu đặt cọc</h2>
        <form className="flex flex-wrap items-end gap-3" onSubmit={event => { event.preventDefault(); setNotice(null); setLookup({ id }); }}>
            <label className="flex flex-col gap-1">Mã khoản cọc
                <input className="rounded border p-2" value={id} inputMode="numeric" pattern="[1-9][0-9]*" required
                    disabled={busy} onChange={event => { setId(event.target.value); setLookup(null); setNotice(null); }} />
            </label>
            <button disabled={busy} className="mc-button">Tra cứu</button>
        </form>
        {reading && <PageSkeleton compact label="Đang tải khoản cọc…" />}
        {submitting && <ClinicNotice>Đang xử lý…</ClinicNotice>}
        {current?.error && <ClinicNotice tone="error">{current.error}</ClinicNotice>}
        {notice && <ClinicNotice tone={notice.tone}>{notice.text}</ClinicNotice>}
        {details && <>
            <p>Lịch #{details.payment.appointmentId} · {details.provider}</p>
            <DepositStatus detail={details.payment} />
            <ul className="space-y-2">
                {details.attempts.map(attempt => <li key={attempt.attemptId}>
                    Lượt #{attempt.attemptId} · {attemptLabels[attempt.status]}
                    {details.provider === 'VNPAY' && attempt.status !== 'SUCCEEDED' &&
                        <button className="ml-3 text-blue-700 underline" disabled={busy} onClick={() => run('PAYMENT_ATTEMPT', attempt.attemptId)}>Đối soát lượt thanh toán</button>}
                </li>)}
                {details.provider === 'VNPAY' && details.payment.refunds.filter(refund => ['PROCESSING', 'RECONCILING'].includes(refund.status))
                    .map(refund => <li key={refund.id}><button className="text-blue-700 underline" disabled={busy} onClick={() => run('REFUND', refund.id)}>Đối soát hoàn tiền #{refund.id}</button></li>)}
            </ul>
            <h3 className="font-semibold">Khoản thu đã xác minh</h3>
            {!details.receipts?.length && <p>Chưa có khoản thu.</p>}
            <ul className="space-y-2">{details.receipts?.map(receipt => <li key={receipt.receiptId} className="break-words rounded-xl border p-3 text-sm">
                <p>Khoản thu #{receipt.receiptId} · Lượt #{receipt.attemptId} · {money(receipt.amountVnd, details.payment.currency)}</p>
                <p>Tham chiếu {receipt.gatewayTransactionNo} · {receipt.disposition}{receipt.refundStatus && ` · ${refundLabels[receipt.refundStatus]}`}</p>
                {receipt.gatewayPaidAt && <p>Thanh toán {new Date(receipt.gatewayPaidAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</p>}
                {receipt.verifiedAt && <p>Xác minh {new Date(receipt.verifiedAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</p>}
            </li>)}</ul>
            <details><summary>Lịch sử sự kiện</summary>
                <ul>{details.events.map((event, index) => <li key={index}>{event.event} · {new Date(event.recordedAt).toLocaleString('vi-VN')}</li>)}</ul>
            </details>
        </>}
    </section>;
}
