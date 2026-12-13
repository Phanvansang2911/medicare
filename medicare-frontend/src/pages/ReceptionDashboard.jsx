import { useEffect, useState } from 'react';
import axiosClient from '../api/axiosClient';

const todayLocal = () => {
  const current = new Date();
  return new Date(current.getTime() - current.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
};
const readableError = (error) => error?.response?.data?.message || 'Không thể xử lý yêu cầu. Kiểm tra kết nối và quyền truy cập.';
const displayTime = (value) => value ? String(value).slice(0, 5) : '--:--';
const statusText = {
  PENDING: 'Chờ bác sĩ', CONFIRMED: 'Đã xác nhận', ARRIVED: 'Đã tiếp nhận',
  COMPLETED: 'Đã khám', CANCELLED: 'Đã hủy', REJECTED: 'Từ chối',
  NO_SHOW: 'Vắng mặt', EXPIRED: 'Hết hạn', WAITING: 'Đang chờ',
  CALLED: 'Đã gọi', SERVING: 'Đang khám', DONE: 'Hoàn tất', SKIPPED: 'Bỏ lượt',
};

export default function ReceptionDashboard() {
  const [date, setDate] = useState(todayLocal);
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [appointments, setAppointments] = useState([]);
  const [totalPages, setTotalPages] = useState(0);
  const [doctors, setDoctors] = useState([]);
  const [doctorId, setDoctorId] = useState('');
  const [tickets, setTickets] = useState([]);
  const [tab, setTab] = useState('appointments');
  const [busyId, setBusyId] = useState(null);
  const [loading, setLoading] = useState(true);
  const [queueLoading, setQueueLoading] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    let active = true;
    axiosClient.get('/doctors')
      .then(({ data }) => {
        if (!active) return;
        const rows = Array.isArray(data) ? data : [];
        setDoctors(rows);
      })
      .catch(() => { if (active) setDoctors([]); });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    let active = true;
    const params = { date, page, size: 20 };
    if (status) params.status = status;
    axiosClient.get('/v2/reception/appointments', { params })
      .then(({ data }) => {
        if (!active) return;
        setAppointments(data?.content || []);
        setTotalPages(data?.totalPages || 0);
        setError('');
      })
      .catch((err) => { if (active) { setAppointments([]); setError(readableError(err)); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [date, status, page, revision]);

  useEffect(() => {
    if (!doctorId) return;
    let active = true;
    axiosClient.get('/v2/reception/queue', {
      params: { date, doctorId: Number(doctorId), page: 0, size: 100 },
    })
      .then(({ data }) => { if (active) setTickets(data?.content || []); })
      .catch((err) => { if (active) { setTickets([]); setError(readableError(err)); } })
      .finally(() => { if (active) setQueueLoading(false); });
    return () => { active = false; };
  }, [date, doctorId, revision]);

  const refresh = () => {
    setLoading(true);
    if (doctorId) setQueueLoading(true);
    setRevision((value) => value + 1);
  };

  const checkIn = async (appointment) => {
    if (!window.confirm(`Tiếp nhận bệnh nhân ${appointment.patientName}?`)) return;
    setBusyId(appointment.appointmentId);
    setError('');
    setMessage('');
    try {
      const { data } = await axiosClient.patch(
        `/v2/reception/appointments/${appointment.appointmentId}/check-in`, {}
      );
      setMessage(`Tiếp nhận thành công. Số thứ tự: ${data.queueNumber}.`);
      if (!doctorId) {
        setQueueLoading(true);
        setDoctorId(String(appointment.doctorId));
      }
      refresh();
    } catch (err) {
      setError(readableError(err));
      refresh();
    } finally {
      setBusyId(null);
    }
  };

  const doctorOptions = [...doctors.map((doctor) => ({
    id: doctor.id, name: doctor.fullName || doctor.name || `Bác sĩ #${doctor.id}`,
  }))];
  for (const appointment of appointments) {
    if (!doctorOptions.some((doctor) => String(doctor.id) === String(appointment.doctorId))) {
      doctorOptions.push({ id: appointment.doctorId, name: appointment.doctorName });
    }
  }

  return (
    <div className="max-w-7xl mx-auto p-4 md:p-8 space-y-6 mc-ops-dashboard">
      <div className="bg-white border border-gray-100 shadow-sm rounded-3xl p-6 md:p-8 flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <p className="text-xs font-bold text-cyan-700 uppercase tracking-widest mb-2">MediCare · Lễ tân</p>
          <h1 className="text-3xl font-extrabold text-slate-800">Tiếp nhận bệnh nhân</h1>
          <p className="text-gray-500 mt-2">Tra cứu lịch khám, check-in và theo dõi hàng đợi theo bác sĩ.</p>
        </div>
        <div className="flex items-center gap-3">
          <label htmlFor="reception-date" className="font-semibold text-gray-600">Ngày khám</label>
          <input id="reception-date" type="date" value={date} onChange={(event) => {
            setLoading(true);
            if (doctorId) setQueueLoading(true);
            setDate(event.target.value);
            setPage(0);
          }}
            className="border rounded-xl px-3 py-2 bg-white" />
          <button onClick={refresh} className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-xl font-semibold">Làm mới</button>
        </div>
      </div>

      {error && <div role="alert" className="bg-red-50 border border-red-200 text-red-700 rounded-xl p-4">{error}</div>}
      {message && <div role="status" className="bg-green-50 border border-green-200 text-green-700 rounded-xl p-4">{message}</div>}

      <div className="flex gap-2 border-b border-gray-200">
        <button onClick={() => setTab('appointments')} className={`px-5 py-3 font-bold ${tab === 'appointments' ? 'border-b-4 border-blue-600 text-blue-700' : 'text-gray-500'}`}>Lịch hẹn</button>
        <button onClick={() => setTab('queue')} className={`px-5 py-3 font-bold ${tab === 'queue' ? 'border-b-4 border-blue-600 text-blue-700' : 'text-gray-500'}`}>Hàng đợi</button>
      </div>

      {tab === 'appointments' ? (
        <section className="bg-white border border-gray-100 shadow-sm rounded-3xl overflow-hidden">
          <div className="px-5 py-4 border-b flex flex-wrap gap-3 items-center justify-between">
            <h2 className="font-bold text-lg text-gray-800">Lịch khám ngày {date}</h2>
            <select aria-label="Lọc trạng thái" value={status} onChange={(event) => { setLoading(true); setStatus(event.target.value); setPage(0); }}
              className="border rounded-xl px-3 py-2">
              <option value="">Tất cả trạng thái</option>
              {['PENDING', 'CONFIRMED', 'ARRIVED', 'COMPLETED', 'CANCELLED', 'REJECTED', 'EXPIRED', 'NO_SHOW']
                .map((value) => <option key={value} value={value}>{statusText[value]}</option>)}
            </select>
          </div>
          {loading ? <p className="p-8 text-gray-500">Đang tải lịch khám...</p> : (
            <div className="overflow-x-auto">
              <table className="min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-slate-500"><tr>
                  <th className="px-5 py-4">Giờ</th><th className="px-5 py-4">Bệnh nhân</th>
                  <th className="px-5 py-4">Bác sĩ</th><th className="px-5 py-4">Trạng thái</th>
                  <th className="px-5 py-4 text-right">Tiếp nhận</th>
                </tr></thead>
                <tbody className="divide-y divide-gray-100">
                  {appointments.map((item) => <tr key={item.appointmentId} className="hover:bg-blue-50/40">
                    <td className="px-5 py-4 font-bold text-blue-700">{displayTime(item.startTime)}</td>
                    <td className="px-5 py-4"><p className="font-bold text-slate-800">{item.patientName}</p><p className="text-gray-500">{item.patientPhone || 'Chưa có SĐT'}</p></td>
                    <td className="px-5 py-4">{item.doctorName}</td>
                    <td className="px-5 py-4">{statusText[item.status] || item.status}</td>
                    <td className="px-5 py-4 text-right">
                      {item.status === 'CONFIRMED' ? <button disabled={busyId !== null}
                        onClick={() => checkIn(item)} className="bg-emerald-600 hover:bg-emerald-700 disabled:opacity-50 text-white px-4 py-2 rounded-xl font-bold">
                        {busyId === item.appointmentId ? 'Đang tiếp nhận...' : 'Check-in'}
                      </button> : <span className="text-gray-400">—</span>}
                    </td>
                  </tr>)}
                  {appointments.length === 0 && <tr><td colSpan={5} className="text-center text-gray-500 p-10">Không có lịch khám phù hợp.</td></tr>}
                </tbody>
              </table>
            </div>
          )}
          <div className="p-4 flex items-center justify-end gap-3 border-t text-sm">
            <button disabled={page === 0 || loading} onClick={() => { setLoading(true); setPage((value) => Math.max(0, value - 1)); }} className="border rounded-lg px-3 py-2 disabled:opacity-40">Trước</button>
            <span>Trang {page + 1}/{Math.max(totalPages, 1)}</span>
            <button disabled={page + 1 >= totalPages || loading} onClick={() => { setLoading(true); setPage((value) => value + 1); }} className="border rounded-lg px-3 py-2 disabled:opacity-40">Sau</button>
          </div>
        </section>
      ) : (
        <section className="bg-white border border-gray-100 shadow-sm rounded-3xl overflow-hidden">
          <div className="p-5 border-b flex flex-wrap items-center gap-3 justify-between">
            <h2 className="font-bold text-lg">Hàng đợi phòng khám</h2>
            <select aria-label="Chọn bác sĩ" value={doctorId} onChange={(event) => {
              const next = event.target.value;
              setTickets([]);
              setQueueLoading(Boolean(next));
              setDoctorId(next);
            }} className="border rounded-xl px-3 py-2 min-w-48">
              <option value="">Chọn bác sĩ</option>
              {doctorOptions.map((doctor) => <option key={doctor.id} value={doctor.id}>{doctor.name}</option>)}
            </select>
          </div>
          {!doctorId ? <p className="p-8 text-gray-500">Chọn bác sĩ để xem hàng đợi.</p> : queueLoading ? <p className="p-8 text-gray-500">Đang tải hàng đợi...</p> : (
            <div className="overflow-x-auto"><table className="min-w-full text-sm text-left">
              <thead className="bg-slate-50 text-slate-500"><tr><th className="px-5 py-4">Số</th><th className="px-5 py-4">Bệnh nhân</th><th className="px-5 py-4">Hàng đợi</th><th className="px-5 py-4">Lượt khám</th></tr></thead>
              <tbody className="divide-y divide-gray-100">
                {tickets.map((ticket) => <tr key={ticket.ticketId}><td className="px-5 py-4 text-blue-700 font-extrabold text-lg">{ticket.queueNumber}</td><td className="px-5 py-4 font-medium">{ticket.patientName}</td><td className="px-5 py-4">{statusText[ticket.queueStatus] || ticket.queueStatus}</td><td className="px-5 py-4">{ticket.visitStatus}</td></tr>)}
                {tickets.length === 0 && <tr><td colSpan={4} className="text-center text-gray-500 p-10">Chưa có bệnh nhân trong hàng đợi.</td></tr>}
              </tbody>
            </table></div>
          )}
        </section>
      )}
    </div>
  );
}
