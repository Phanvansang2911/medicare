import { useEffect, useState } from 'react';
import axiosClient from '../api/axiosClient';
import { ClinicEmptyState, ClinicNotice, ConfirmDialog, PageSkeleton, StatusBadge } from '../components/ClinicUI';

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
  const [checkInError, setCheckInError] = useState('');
  const [queueError, setQueueError] = useState('');
  const [selectedAppointment, setSelectedAppointment] = useState(null);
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
        setAppointments((data?.content || []).filter(appointment => appointment.status !== 'PENDING_PAYMENT'));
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
      .then(({ data }) => { if (active) { setTickets(data?.content || []); setQueueError(''); } })
      .catch((err) => { if (active) { setTickets([]); setQueueError(readableError(err)); } })
      .finally(() => { if (active) setQueueLoading(false); });
    return () => { active = false; };
  }, [date, doctorId, revision]);

  const refresh = () => {
    setLoading(true);
    if (doctorId) setQueueLoading(true);
    setRevision((value) => value + 1);
  };

  const checkIn = async (appointment) => {
    if (busyId !== null) return;
    setSelectedAppointment(null);
    setBusyId(appointment.appointmentId);
    setCheckInError('');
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
      setCheckInError(readableError(err));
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
    <div className="max-w-7xl mx-auto p-4 md:p-8 space-y-5 mc-ops-dashboard mc-premium-page mc-operations-page">
      <div className="mc-premium-heading flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <h1 className="text-3xl font-extrabold text-slate-800">Tiếp nhận bệnh nhân</h1>
          <p className="text-gray-500 mt-2">Tra cứu lịch khám, check-in và theo dõi hàng đợi theo bác sĩ.</p>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <label htmlFor="reception-date" className="font-semibold text-gray-600">Ngày khám</label>
          <input id="reception-date" type="date" value={date} onChange={(event) => {
            if (!event.target.value) return;
            setLoading(true);
            if (doctorId) setQueueLoading(true);
            setCheckInError('');
            setMessage('');
            setDate(event.target.value);
            setPage(0);
          }}
            className="border rounded-xl px-3 py-2 bg-white" />
          <button onClick={refresh} disabled={loading || queueLoading || busyId !== null} className="mc-button mc-button--secondary">Làm mới</button>
        </div>
      </div>

      {tab === 'appointments' && error && <ClinicNotice tone="error">{error}</ClinicNotice>}
      {tab === 'queue' && doctorId && queueError && <ClinicNotice tone="error">{queueError}</ClinicNotice>}
      {checkInError && <ClinicNotice tone="error">{checkInError}</ClinicNotice>}
      {message && <ClinicNotice tone="success">{message}</ClinicNotice>}

      <div className="mc-tabs" role="group" aria-label="Khu vực tiếp nhận">
        <button type="button" aria-pressed={tab === 'appointments'} onClick={() => setTab('appointments')}>Lịch hẹn</button>
        <button type="button" aria-pressed={tab === 'queue'} onClick={() => setTab('queue')}>Hàng đợi</button>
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
          {loading ? <PageSkeleton compact label="Đang tải lịch khám…" /> : error ? null : appointments.length === 0 ? (
            <ClinicEmptyState title="Không có lịch khám phù hợp." />
          ) : (
            <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Lịch hẹn tiếp nhận">
              <table className="mc-ops-table min-w-full text-left text-sm">
                <thead className="bg-slate-50 text-slate-500"><tr>
                  <th className="px-5 py-4">Giờ</th><th className="px-5 py-4">Bệnh nhân</th>
                  <th className="px-5 py-4">Bác sĩ</th><th className="px-5 py-4">Trạng thái</th>
                  <th className="px-5 py-4 text-right">Tiếp nhận</th>
                </tr></thead>
                <tbody className="divide-y divide-gray-100">
                  {appointments.map((item) => <tr key={item.appointmentId} className="hover:bg-blue-50/40">
                    <td className="px-5 py-4 font-bold text-blue-700 mc-table-time">{displayTime(item.startTime)}</td>
                    <td className="px-5 py-4"><p className="font-bold text-slate-800">{item.patientName}</p><p className="text-gray-500">{item.patientPhone || 'Chưa có SĐT'}</p></td>
                    <td className="px-5 py-4">{item.doctorName}</td>
                    <td className="px-5 py-4"><StatusBadge status={item.status} label={statusText[item.status]} /></td>
                    <td className="px-5 py-4 text-right">
                      {item.status === 'CONFIRMED' ? <button disabled={busyId !== null}
                        onClick={() => setSelectedAppointment(item)} className="mc-button">
                        {busyId === item.appointmentId ? 'Đang tiếp nhận...' : 'Check-in'}
                      </button> : <span className="text-gray-400">—</span>}
                    </td>
                  </tr>)}
                </tbody>
              </table>
            </div>
          )}
          <nav aria-label="Phân trang lịch hẹn" className="p-4 flex flex-wrap items-center justify-end gap-3 border-t text-sm">
            <button disabled={page === 0 || loading} onClick={() => { setLoading(true); setPage((value) => Math.max(0, value - 1)); }} className="mc-button mc-button--secondary">Trước</button>
            <span>Trang {page + 1}/{Math.max(totalPages, 1)}</span>
            <button disabled={page + 1 >= totalPages || loading} onClick={() => { setLoading(true); setPage((value) => value + 1); }} className="mc-button mc-button--secondary">Sau</button>
          </nav>
        </section>
      ) : (
        <section className="bg-white border border-gray-100 shadow-sm rounded-3xl overflow-hidden">
          <div className="p-5 border-b flex flex-wrap items-center gap-3 justify-between">
            <h2 className="font-bold text-lg">Hàng đợi phòng khám</h2>
            <select aria-label="Chọn bác sĩ" value={doctorId} onChange={(event) => {
              const next = event.target.value;
              setTickets([]);
              setQueueError('');
              setQueueLoading(Boolean(next));
              setDoctorId(next);
            }} className="border rounded-xl px-3 py-2 min-w-48">
              <option value="">Chọn bác sĩ</option>
              {doctorOptions.map((doctor) => <option key={doctor.id} value={doctor.id}>{doctor.name}</option>)}
            </select>
          </div>
          {!doctorId ? <ClinicEmptyState title="Chọn bác sĩ để xem hàng đợi." /> : queueLoading ? <PageSkeleton compact label="Đang tải hàng đợi…" /> : queueError ? null : tickets.length === 0 ? (
            <ClinicEmptyState title="Chưa có bệnh nhân trong hàng đợi." />
          ) : (
            <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Hàng đợi tiếp nhận"><table className="min-w-full text-sm text-left">
              <thead className="bg-slate-50 text-slate-500"><tr><th className="px-5 py-4">Số</th><th className="px-5 py-4">Bệnh nhân</th><th className="px-5 py-4">Hàng đợi</th><th className="px-5 py-4">Lượt khám</th></tr></thead>
              <tbody className="divide-y divide-gray-100">
                {tickets.map((ticket) => <tr key={ticket.ticketId}><td className="px-5 py-4 text-blue-700 font-extrabold text-lg">{ticket.queueNumber}</td><td className="px-5 py-4 font-medium">{ticket.patientName}</td><td className="px-5 py-4"><StatusBadge status={ticket.queueStatus} label={statusText[ticket.queueStatus]} /></td><td className="px-5 py-4"><StatusBadge status={ticket.visitStatus} /></td></tr>)}
              </tbody>
            </table></div>
          )}
        </section>
      )}
      {selectedAppointment && <ConfirmDialog title="Tiếp nhận bệnh nhân"
        description={`Xác nhận check-in cho ${selectedAppointment.patientName} và cấp số thứ tự.`}
        confirmLabel="Xác nhận tiếp nhận" onClose={() => setSelectedAppointment(null)} onConfirm={() => checkIn(selectedAppointment)} />}
    </div>
  );
}
