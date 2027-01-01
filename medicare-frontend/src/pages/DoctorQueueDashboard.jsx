import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import { ClinicEmptyState, ClinicNotice, ConfirmDialog, PageSkeleton, StatusBadge } from '../components/ClinicUI';

const todayLocal = () => {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
};
const readableError = (error) => error?.response?.data?.message || 'Thao tác thất bại. Vui lòng kiểm tra lại.';

export default function DoctorQueueDashboard() {
  const [date, setDate] = useState(todayLocal);
  const [tickets, setTickets] = useState([]);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [actionError, setActionError] = useState('');
  const [message, setMessage] = useState('');
  const [notes, setNotes] = useState({});
  const [completion, setCompletion] = useState(null);
  const refresh = () => {
    setLoading(true);
    setLoadError('');
    setRevision((value) => value + 1);
  };

  useEffect(() => {
    let active = true;
    axiosClient.get('/v2/doctor/queue', { params: { date, page: 0, size: 100 } })
      .then(({ data }) => { if (active) setTickets(data?.content || []); })
      .catch((err) => { if (active) { setLoadError(readableError(err)); setTickets([]); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [date, revision]);

  const execute = async (route, payload, success) => {
    setBusy(true);
    setMessage('');
    setActionError('');
    try {
      await axiosClient[route.method](route.url, payload);
      setMessage(success);
    } catch (err) {
      setActionError(readableError(err));
    } finally {
      setBusy(false);
      refresh();
    }
  };

  const activeTicket = tickets.some((ticket) => ['CALLED', 'SERVING'].includes(ticket.queueStatus));
  const called = tickets.filter((ticket) => ticket.queueStatus === 'CALLED');
  const serving = tickets.filter((ticket) => ticket.queueStatus === 'SERVING');
  const waiting = tickets.filter((ticket) => ticket.queueStatus === 'WAITING');

  const complete = (ticket) => {
    const doctorNote = (notes[ticket.visitId] || '').trim();
    if (!doctorNote) { setActionError('Nhập ghi chú bác sĩ trước khi hoàn thành khám.'); return; }
    setCompletion(null);
    execute({ method: 'patch', url: `/v2/doctor/visits/${ticket.visitId}/complete` }, { doctorNote }, 'Đã hoàn thành lượt khám.');
  };

  return (
    <div className="max-w-7xl mx-auto p-4 md:p-8 space-y-6 mc-ops-dashboard mc-premium-page mc-operations-page">
      <div className="mc-premium-heading flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <p className="text-xs font-bold text-blue-700 uppercase tracking-widest mb-2">MediCare · Bác sĩ</p>
          <h1 className="text-3xl font-extrabold text-slate-800">Hàng đợi khám bệnh</h1>
          <p className="text-gray-500 mt-2">Gọi bệnh nhân, bắt đầu và hoàn thành lượt khám.</p>
          <Link to="/doctor" className="inline-block mt-3 text-blue-700 hover:underline font-semibold">Quay lại quản lý lịch hẹn</Link>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <label htmlFor="doctor-queue-date" className="font-semibold text-gray-600">Ngày khám</label>
          <input id="doctor-queue-date" type="date" value={date} onChange={(event) => {
            if (!event.target.value) return;
            setLoading(true); setLoadError(''); setActionError(''); setMessage(''); setDate(event.target.value);
          }} className="border rounded-xl px-3 py-2" />
          <button onClick={refresh} disabled={loading || busy} className="mc-button mc-button--secondary">Làm mới</button>
        </div>
      </div>

      {loadError && <ClinicNotice tone="error">{loadError}</ClinicNotice>}
      {actionError && <ClinicNotice tone="error">{actionError}</ClinicNotice>}
      {message && <ClinicNotice tone="success">{message}</ClinicNotice>}

      <div className="mc-queue-metrics">
        {[['Đang chờ', waiting.length], ['Đã gọi', called.length], ['Đang khám', serving.length]].map(([label, count]) =>
          <div key={label} className="bg-white border border-gray-100 rounded-2xl p-5 shadow-sm"><p className="text-gray-500 text-sm font-medium">{label}</p><p className="text-3xl font-extrabold text-blue-700 mt-1">{loading || loadError ? '—' : count}</p></div>
        )}
      </div>

      <section className="bg-white border border-gray-100 shadow-sm rounded-3xl p-5 md:p-7">
        <div className="flex flex-wrap gap-3 items-center justify-between">
          <div><h2 className="text-xl font-bold text-slate-800">Gọi bệnh nhân tiếp theo</h2><p className="text-sm text-gray-500 mt-1">Bác sĩ cần hoàn thành lượt đang gọi hoặc đang khám trước khi gọi lượt khác.</p></div>
          <button disabled={busy || activeTicket || loading || waiting.length === 0 || date !== todayLocal()}
            onClick={() => execute({ method: 'post', url: '/v2/doctor/queue/call-next' }, {}, 'Đã gọi bệnh nhân tiếp theo.')}
            className="mc-button">Gọi số tiếp theo</button>
        </div>
      </section>

      <section className="bg-white border border-gray-100 shadow-sm rounded-3xl overflow-hidden">
        <div className="p-5 border-b"><h2 className="text-lg font-bold text-slate-800">Danh sách hàng đợi · {date}</h2></div>
        {loading ? <PageSkeleton compact label="Đang tải hàng đợi…" /> : loadError ? null : tickets.length === 0 ? (
          <ClinicEmptyState title="Không có bệnh nhân trong hàng đợi ngày này." />
        ) : (
          <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Danh sách hàng đợi"><table className="mc-ops-table min-w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500"><tr>
              <th className="px-5 py-4">Số</th><th className="px-5 py-4">Bệnh nhân</th><th className="px-5 py-4">Trạng thái</th><th className="px-5 py-4">Thao tác</th>
            </tr></thead>
            <tbody className="divide-y divide-gray-100">
              {tickets.map((ticket) => <tr key={ticket.ticketId}>
                <td className="px-5 py-4 font-extrabold text-blue-700 text-xl">{ticket.queueNumber}</td>
                <td className="px-5 py-4 font-semibold">{ticket.patientName}</td>
                <td className="px-5 py-4"><StatusBadge status={ticket.queueStatus} label={ticket.queueStatus === 'WAITING' ? 'Chờ gọi' : undefined} /></td>
                <td className="px-5 py-4">
                  {ticket.queueStatus === 'CALLED' && <button disabled={busy} onClick={() => execute(
                    { method: 'patch', url: `/v2/doctor/visits/${ticket.visitId}/start` }, {}, 'Đã bắt đầu khám.'
                  )} className="mc-button">Bắt đầu khám</button>}
                  {ticket.queueStatus === 'SERVING' && <div className="flex flex-col gap-2 max-w-sm">
                    <label className="text-xs font-medium text-gray-600" htmlFor={`doctor-note-${ticket.visitId}`}>Ghi chú kết quả khám</label>
                    <textarea id={`doctor-note-${ticket.visitId}`} rows={2} maxLength={2000} value={notes[ticket.visitId] || ''}
                      onChange={(event) => setNotes((current) => ({ ...current, [ticket.visitId]: event.target.value }))}
                      className="border rounded-lg px-3 py-2" placeholder="Ghi chú bác sĩ..." />
                    <button disabled={busy || !(notes[ticket.visitId] || '').trim()} onClick={() => setCompletion(ticket)} className="mc-button">Hoàn thành khám</button>
                  </div>}
                  {ticket.queueStatus === 'WAITING' && <span className="text-gray-400">Đang chờ gọi</span>}
                  {ticket.queueStatus === 'DONE' && <span className="text-green-700 font-semibold">Hoàn tất</span>}
                </td>
              </tr>)}
            </tbody>
          </table></div>
        )}
      </section>
      {completion && <ConfirmDialog title="Hoàn thành lượt khám" description={`Xác nhận lưu ghi chú và hoàn thành lượt số ${completion.queueNumber}.`}
        confirmLabel="Xác nhận hoàn thành" onClose={() => setCompletion(null)} onConfirm={() => complete(completion)} />}
    </div>
  );
}
