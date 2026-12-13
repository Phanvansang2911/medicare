import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';

const todayLocal = () => {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
};
const readableError = (error) => error?.response?.data?.message || 'Thao tác thất bại. Vui lòng kiểm tra lại.';
const statusText = { WAITING: 'Chờ gọi', CALLED: 'Đã gọi', SERVING: 'Đang khám', DONE: 'Đã hoàn thành', IN_PROGRESS: 'Đang khám', COMPLETED: 'Hoàn tất' };

export default function DoctorQueueDashboard() {
  const [date, setDate] = useState(todayLocal);
  const [tickets, setTickets] = useState([]);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [notes, setNotes] = useState({});
  const refresh = () => {
    setLoading(true);
    setError('');
    setRevision((value) => value + 1);
  };

  useEffect(() => {
    let active = true;
    axiosClient.get('/v2/doctor/queue', { params: { date, page: 0, size: 100 } })
      .then(({ data }) => { if (active) setTickets(data?.content || []); })
      .catch((err) => { if (active) { setError(readableError(err)); setTickets([]); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [date, revision]);

  const execute = async (route, payload, success) => {
    setBusy(true);
    setMessage('');
    setError('');
    try {
      await axiosClient[route.method](route.url, payload);
      setMessage(success);
    } catch (err) {
      setError(readableError(err));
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
    if (!doctorNote) { setError('Nhập ghi chú bác sĩ trước khi hoàn thành khám.'); return; }
    if (!window.confirm(`Hoàn thành lượt khám số ${ticket.queueNumber}?`)) return;
    execute({ method: 'patch', url: `/v2/doctor/visits/${ticket.visitId}/complete` }, { doctorNote }, 'Đã hoàn thành lượt khám.');
  };

  return (
    <div className="max-w-7xl mx-auto p-4 md:p-8 space-y-6 mc-ops-dashboard">
      <div className="bg-white border border-gray-100 shadow-sm rounded-3xl p-6 md:p-8 flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <p className="text-xs font-bold text-blue-700 uppercase tracking-widest mb-2">MediCare · Bác sĩ</p>
          <h1 className="text-3xl font-extrabold text-slate-800">Hàng đợi khám bệnh</h1>
          <p className="text-gray-500 mt-2">Gọi bệnh nhân, bắt đầu và hoàn thành lượt khám.</p>
          <Link to="/doctor" className="inline-block mt-3 text-blue-700 hover:underline font-semibold">Quay lại quản lý lịch hẹn</Link>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <label htmlFor="doctor-queue-date" className="font-semibold text-gray-600">Ngày khám</label>
          <input id="doctor-queue-date" type="date" value={date} onChange={(event) => { setLoading(true); setError(''); setDate(event.target.value); }} className="border rounded-xl px-3 py-2" />
          <button onClick={refresh} className="border border-blue-200 text-blue-700 px-4 py-2 rounded-xl font-semibold">Làm mới</button>
        </div>
      </div>

      {error && <div role="alert" className="bg-red-50 border border-red-200 text-red-700 rounded-xl p-4">{error}</div>}
      {message && <div role="status" className="bg-emerald-50 border border-emerald-200 text-emerald-700 rounded-xl p-4">{message}</div>}

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        {[['Đang chờ', waiting.length], ['Đã gọi', called.length], ['Đang khám', serving.length]].map(([label, count]) =>
          <div key={label} className="bg-white border border-gray-100 rounded-2xl p-5 shadow-sm"><p className="text-gray-500 text-sm font-medium">{label}</p><p className="text-3xl font-extrabold text-blue-700 mt-1">{count}</p></div>
        )}
      </div>

      <section className="bg-white border border-gray-100 shadow-sm rounded-3xl p-5 md:p-7">
        <div className="flex flex-wrap gap-3 items-center justify-between">
          <div><h2 className="text-xl font-bold text-slate-800">Gọi bệnh nhân tiếp theo</h2><p className="text-sm text-gray-500 mt-1">Bác sĩ cần hoàn thành lượt đang gọi hoặc đang khám trước khi gọi lượt khác.</p></div>
          <button disabled={busy || activeTicket || loading || waiting.length === 0 || date !== todayLocal()}
            onClick={() => execute({ method: 'post', url: '/v2/doctor/queue/call-next' }, {}, 'Đã gọi bệnh nhân tiếp theo.')}
            className="px-5 py-3 bg-blue-600 hover:bg-blue-700 disabled:bg-gray-300 disabled:cursor-not-allowed rounded-xl font-bold text-white">Gọi số tiếp theo</button>
        </div>
      </section>

      <section className="bg-white border border-gray-100 shadow-sm rounded-3xl overflow-hidden">
        <div className="p-5 border-b"><h2 className="text-lg font-bold text-slate-800">Danh sách hàng đợi · {date}</h2></div>
        {loading ? <p className="p-8 text-gray-500">Đang tải hàng đợi...</p> : (
          <div className="overflow-x-auto"><table className="min-w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500"><tr>
              <th className="px-5 py-4">Số</th><th className="px-5 py-4">Bệnh nhân</th><th className="px-5 py-4">Trạng thái</th><th className="px-5 py-4">Thao tác</th>
            </tr></thead>
            <tbody className="divide-y divide-gray-100">
              {tickets.map((ticket) => <tr key={ticket.ticketId}>
                <td className="px-5 py-4 font-extrabold text-blue-700 text-xl">{ticket.queueNumber}</td>
                <td className="px-5 py-4 font-semibold">{ticket.patientName}</td>
                <td className="px-5 py-4">{statusText[ticket.queueStatus] || ticket.queueStatus}</td>
                <td className="px-5 py-4">
                  {ticket.queueStatus === 'CALLED' && <button disabled={busy} onClick={() => execute(
                    { method: 'patch', url: `/v2/doctor/visits/${ticket.visitId}/start` }, {}, 'Đã bắt đầu khám.'
                  )} className="px-4 py-2 rounded-lg font-semibold bg-cyan-600 text-white disabled:opacity-50">Bắt đầu khám</button>}
                  {ticket.queueStatus === 'SERVING' && <div className="flex flex-col gap-2 max-w-sm">
                    <label className="text-xs font-medium text-gray-600" htmlFor={`doctor-note-${ticket.visitId}`}>Ghi chú kết quả khám</label>
                    <textarea id={`doctor-note-${ticket.visitId}`} rows={2} maxLength={2000} value={notes[ticket.visitId] || ''}
                      onChange={(event) => setNotes((current) => ({ ...current, [ticket.visitId]: event.target.value }))}
                      className="border rounded-lg px-3 py-2" placeholder="Ghi chú bác sĩ..." />
                    <button disabled={busy || !(notes[ticket.visitId] || '').trim()} onClick={() => complete(ticket)} className="px-4 py-2 rounded-lg font-semibold bg-emerald-600 text-white disabled:opacity-50">Hoàn thành khám</button>
                  </div>}
                  {ticket.queueStatus === 'WAITING' && <span className="text-gray-400">Đang chờ gọi</span>}
                  {ticket.queueStatus === 'DONE' && <span className="text-green-700 font-semibold">Hoàn tất</span>}
                </td>
              </tr>)}
              {tickets.length === 0 && <tr><td colSpan={4} className="text-center text-gray-500 p-10">Không có bệnh nhân trong hàng đợi ngày này.</td></tr>}
            </tbody>
          </table></div>
        )}
      </section>
    </div>
  );
}
