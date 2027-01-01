import { attemptLabels, depositLabels, money, refundLabels } from '../utils/deposit';

export default function DepositStatus({ detail }) {
    return <div className="space-y-2 text-sm text-slate-700">
        <p><strong>Khoản cọc:</strong> {money(detail.amountVnd, detail.currency)} · {depositLabels[detail.depositStatus ?? detail.status]}</p>
        {detail.attemptStatus && <p><strong>Lượt thanh toán:</strong> {attemptLabels[detail.attemptStatus]}</p>}
        {detail.refunds?.map(refund => <p key={refund.id}><strong>{refundLabels[refund.status]}:</strong> {money(refund.amountVnd, detail.currency)}</p>)}
    </div>;
}
