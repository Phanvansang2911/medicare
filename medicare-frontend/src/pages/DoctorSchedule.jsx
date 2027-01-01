import { useEffect, useRef, useState } from 'react';
import axiosClient from '../api/axiosClient';
import { ClinicEmptyState, ClinicNotice, ConfirmDialog, PageSkeleton } from '../components/ClinicUI';
import { toast } from '../utils/toast';

const dayNames = ['Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy', 'Chủ nhật'];
const initialForm = () => ({ dayOfWeek: 1, startTime: '08:00', endTime: '12:00', effectiveFrom: new Date().toISOString().slice(0, 10) });

export default function DoctorSchedule() {
    const [schedules, setSchedules] = useState([]);
    const [loading, setLoading] = useState(true);
    const [loadError, setLoadError] = useState('');
    const [formError, setFormError] = useState('');
    const [busy, setBusy] = useState(false);
    const [editingId, setEditingId] = useState(null);
    const [deleteShift, setDeleteShift] = useState(null);
    const [formData, setFormData] = useState(initialForm);
    const formTitle = useRef(null);

    function fetchSchedules(signal) {
        return axiosClient.get('/doctor/schedules', { signal })
            .then(({ data }) => {
                if (signal?.aborted) return;
                setSchedules(data);
                setLoadError('');
            })
            .catch(() => { if (!signal?.aborted) setLoadError('Không thể tải thời khóa biểu.'); })
            .finally(() => { if (!signal?.aborted) setLoading(false); });
    }

    useEffect(() => {
        const controller = new AbortController();
        fetchSchedules(controller.signal);
        return () => controller.abort();
    }, []);

    function resetForm() {
        setEditingId(null);
        setFormData(initialForm());
        setFormError('');
    }

    async function save(event) {
        event.preventDefault();
        if (busy) return;
        if (formData.startTime >= formData.endTime) {
            setFormError('Giờ kết thúc phải sau giờ bắt đầu.');
            return;
        }
        setBusy(true);
        setFormError('');
        try {
            if (editingId) await axiosClient.put(`/doctor/schedules/${editingId}`, formData);
            else await axiosClient.post('/doctor/schedules', formData);
            toast.success(editingId ? 'Đã cập nhật ca làm việc.' : 'Đã thêm ca làm việc.');
            resetForm();
            await fetchSchedules();
        } catch (error) {
            setFormError(error.response?.data?.message || 'Không thể lưu ca làm việc.');
        } finally {
            setBusy(false);
        }
    }

    async function remove() {
        if (busy || !deleteShift) return;
        const id = deleteShift.id;
        setDeleteShift(null);
        setBusy(true);
        try {
            await axiosClient.delete(`/doctor/schedules/${id}`);
            if (editingId === id) resetForm();
            toast.success('Đã xóa ca làm việc.');
            await fetchSchedules();
        } catch (error) {
            toast.error(error.response?.data?.message || 'Không thể xóa ca làm việc.');
        } finally {
            setBusy(false);
        }
    }

    function edit(shift) {
        setEditingId(shift.id);
        setFormError('');
        setFormData({ dayOfWeek: shift.dayOfWeek, startTime: shift.startTime.slice(0, 5),
            endTime: shift.endTime.slice(0, 5), effectiveFrom: shift.effectiveFrom });
        formTitle.current?.focus();
    }

    return (
        <div className="mc-premium-page mc-operations-page max-w-7xl mx-auto p-4 md:p-8">
            <header className="mc-premium-heading">
                <h1 className="text-3xl font-extrabold">Quản lý ca làm việc</h1>
                <p className="text-slate-600 mt-2">Thiết lập ca hằng tuần để hệ thống tạo khung giờ khám.</p>
            </header>
            <div className="mc-schedule-layout">
                <section className="mc-panel" aria-labelledby="schedule-form-title">
                    <h2 className="text-xl font-bold mb-4" ref={formTitle} tabIndex={-1} id="schedule-form-title">
                        {editingId ? 'Sửa ca làm việc' : 'Đăng ký ca mới'}
                    </h2>
                    <form onSubmit={save} className="space-y-4">
                        <label className="mc-form-field">Thứ trong tuần
                            <select value={formData.dayOfWeek} onChange={event => setFormData({ ...formData, dayOfWeek: Number(event.target.value) })}>
                                {dayNames.map((day, index) => <option value={index + 1} key={day}>{day}</option>)}
                            </select>
                        </label>
                        <div className="grid grid-cols-1 min-[390px]:grid-cols-2 gap-3">
                            <label className="mc-form-field">Bắt đầu
                                <input type="time" required value={formData.startTime} onChange={event => setFormData({ ...formData, startTime: event.target.value })} />
                            </label>
                            <label className="mc-form-field">Kết thúc
                                <input type="time" required value={formData.endTime} onChange={event => setFormData({ ...formData, endTime: event.target.value })} />
                            </label>
                        </div>
                        <label className="mc-form-field">Hiệu lực từ
                            <input type="date" required value={formData.effectiveFrom} onChange={event => setFormData({ ...formData, effectiveFrom: event.target.value })} />
                        </label>
                        {formError && <ClinicNotice tone="error">{formError}</ClinicNotice>}
                        <div className="flex flex-wrap gap-2">
                            <button className="mc-button" type="submit" disabled={busy}>{busy ? 'Đang xử lý…' : editingId ? 'Lưu thay đổi' : 'Tạo ca làm việc'}</button>
                            {editingId && <button className="mc-button mc-button--secondary" type="button" disabled={busy} onClick={resetForm}>Hủy chỉnh sửa</button>}
                        </div>
                    </form>
                </section>
                <section className="mc-panel" aria-labelledby="week-title">
                    <h2 id="week-title" className="text-xl font-bold mb-4">Thời khóa biểu tuần</h2>
                    {loading ? <PageSkeleton compact label="Đang tải ca làm việc…" /> : loadError ? (
                        <ClinicNotice tone="error">{loadError} <button className="underline" onClick={() => { setLoading(true); fetchSchedules(); }}>Thử lại</button></ClinicNotice>
                    ) : schedules.length === 0 ? <ClinicEmptyState title="Chưa có ca làm việc." /> : (
                        <div className="mc-week-grid">
                            {dayNames.map((day, index) => {
                                const shifts = schedules.filter(item => item.dayOfWeek === index + 1)
                                    .sort((first, second) => first.startTime.localeCompare(second.startTime));
                                return <div className="mc-week-day" key={day}>
                                    <h3>{day}</h3>
                                    {shifts.length === 0 ? <p className="text-sm text-slate-500">Chưa có ca</p> : shifts.map(shift => (
                                        <div className="mc-shift" data-selected={editingId === shift.id} key={shift.id}>
                                            <p className="font-bold">{shift.startTime.slice(0, 5)}–{shift.endTime.slice(0, 5)}</p>
                                            <p className="text-sm text-slate-600">Từ {shift.effectiveFrom.split('-').reverse().join('/')}</p>
                                            <div className="flex flex-wrap gap-2 mt-2">
                                                <button type="button" className="mc-button mc-button--secondary" disabled={busy} onClick={() => edit(shift)}>Sửa</button>
                                                <button type="button" className="mc-button mc-button--secondary" disabled={busy} onClick={() => setDeleteShift(shift)}>Xóa</button>
                                            </div>
                                        </div>
                                    ))}
                                </div>;
                            })}
                        </div>
                    )}
                </section>
            </div>
            {deleteShift && <ConfirmDialog title="Xóa ca làm việc" description="Các khung giờ chưa được đặt trong ca này sẽ bị hủy."
                confirmLabel="Xóa ca" danger onClose={() => setDeleteShift(null)} onConfirm={remove} />}
        </div>
    );
}
