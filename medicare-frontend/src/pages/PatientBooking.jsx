import { useState, useEffect, useRef } from 'react';
import { useNavigate, useLocation, Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import { money, paymentPath, requestError } from '../utils/deposit';
import { ClinicEmptyState, ClinicNotice, PageSkeleton } from '../components/ClinicUI';
import { toast } from '../utils/toast';

export default function PatientBooking() {
    const navigate = useNavigate();
    const location = useLocation();

    const [specialties, setSpecialties] = useState([]);
    const [doctors, setDoctors] = useState([]);
    const [slots, setSlots] = useState([]);

    const [selectedSpec, setSelectedSpec] = useState('');
    const [selectedDoctor, setSelectedDoctor] = useState('');
    const [selectedDate, setSelectedDate] = useState(() => {
        const tomorrow = new Date();
        tomorrow.setDate(tomorrow.getDate() + 1);
        return new Date(tomorrow.getTime() - tomorrow.getTimezoneOffset() * 60000)
            .toISOString().slice(0, 10);
    });
    const [selectedSlot, setSelectedSlot] = useState(null);
    const [reason, setReason] = useState('');

    const [loading, setLoading] = useState(false);
    const bookingAttemptRef = useRef(null);
    const bookingInFlightRef = useRef(false);
    const [loadingSlots, setLoadingSlots] = useState(false);
    const [error, setError] = useState('');
    const [specialtyError, setSpecialtyError] = useState('');
    const [doctorError, setDoctorError] = useState('');
    const [slotError, setSlotError] = useState('');
    const [loadingSpecialties, setLoadingSpecialties] = useState(true);
    const [loadingDoctors, setLoadingDoctors] = useState(false);
    const [retry, setRetry] = useState({ specialties: 0, doctors: 0, slots: 0 });
    const [quote, setQuote] = useState(null);
    const [quoteError, setQuoteError] = useState('');
    const [quoteRevision, refreshQuote] = useState(0);
    const slotId = selectedSlot?.id;

    useEffect(() => {
        if (!slotId) return;
        const controller = new AbortController();
        axiosClient.get('/appointments/deposit-quote', {
            params: { slotId }, signal: controller.signal, timeout: 12000
        }).then(({ data }) => {
            if (!controller.signal.aborted) setQuote({ data, slotId, revision: quoteRevision });
        }).catch(error => {
            if (!controller.signal.aborted) setQuoteError(requestError(error, 'Không thể lấy báo giá.'));
        });
        return () => controller.abort();
    }, [slotId, quoteRevision]);
    const activeQuote = quote && quote.slotId === slotId && quote.revision === quoteRevision ? quote.data : null;
    const retryQuote = () => { setQuoteError(''); refreshQuote(value => value + 1); };

    // Lấy tham số từ URL (nếu có)
    const queryParams = new URLSearchParams(location.search);
    const urlSpecId = queryParams.get('specialtyId');
    const urlDocId = queryParams.get('doctorId');
    const urlSearch = queryParams.get('search');

    // 1. Tải chuyên khoa
    useEffect(() => {
        const controller = new AbortController();
        axiosClient.get('/specialties', { signal: controller.signal })
            .then(res => {
                if (controller.signal.aborted) return;
                setSpecialties(res.data);
                if (urlSpecId) { setLoadingDoctors(true); setSelectedSpec(urlSpecId); }
            })
            .catch(() => { if (!controller.signal.aborted) setSpecialtyError('Không thể tải chuyên khoa.'); })
            .finally(() => { if (!controller.signal.aborted) setLoadingSpecialties(false); });
        return () => controller.abort();
    }, [urlSpecId, retry.specialties]);

    // 2. Tải bác sĩ khi chọn chuyên khoa
    useEffect(() => {
        if (selectedSpec || urlSearch) {
            const controller = new AbortController();
            let apiUrl = `/doctors?`;
            if (selectedSpec) apiUrl += `specialtyId=${selectedSpec}&`;
            if (urlSearch) apiUrl += `keyword=${encodeURIComponent(urlSearch)}`;

            axiosClient.get(apiUrl, { signal: controller.signal })
                .then(res => {
                    if (controller.signal.aborted) return;
                    setDoctors(res.data);
                    if (urlDocId && res.data.some(doctor => String(doctor.id) === urlDocId)) {
                        setLoadingSlots(true);
                        setSelectedSlot(null);
                        setSelectedDoctor(urlDocId);
                    } else {
                        setSelectedDoctor('');
                        setLoadingSlots(false);
                    }
                    setSlots([]);
                })
                .catch(() => { if (!controller.signal.aborted) setDoctorError('Không thể tải danh sách bác sĩ.'); })
                .finally(() => { if (!controller.signal.aborted) setLoadingDoctors(false); });
            return () => controller.abort();
        }
    }, [selectedSpec, urlSearch, urlDocId, retry.doctors]);

    // 3. Tải Slot trống khi chọn Bác sĩ & Ngày
    useEffect(() => {
        if (!selectedDoctor || !selectedDate) return;
        const controller = new AbortController();
        axiosClient.get(`/doctors/${selectedDoctor}/slots?date=${selectedDate}`, {
            signal: controller.signal,
        })
            .then(res => {
                if (controller.signal.aborted) return;
                const availableSlots = res.data.filter(slot => slot.status === 'AVAILABLE');
                setSlots(availableSlots);
            })
            .catch(err => {
                if (controller.signal.aborted || err.code === 'ERR_CANCELED') return;
                setSlotError('Không thể tải khung giờ khám.');
                setSlots([]);
            })
            .finally(() => {
                if (!controller.signal.aborted) setLoadingSlots(false);
            });
        return () => controller.abort();
    }, [selectedDoctor, selectedDate, retry.slots]);

    // 4. Đặt lịch
    const handleBook = async () => {
        setError('');

        // 1. Kiểm tra xem đã đăng nhập chưa
        const token = localStorage.getItem('token');
        if (!token) {
            return setError('Bạn cần đăng nhập để thực hiện đặt lịch. Vui lòng đăng nhập!');
        }

        if (!selectedSlot) return setError('Vui lòng chọn một khung giờ khám ở Bước 4.');
        if (!reason.trim()) return setError('Vui lòng nhập lý do khám ở Bước 5.');

        if (bookingInFlightRef.current || !activeQuote) return;
        const payload = { slotId: selectedSlot.id, reason };
        if (activeQuote.required) payload.quoteVersion = activeQuote.quoteVersion;
        const signature = JSON.stringify(payload);
        if (!bookingAttemptRef.current || bookingAttemptRef.current.signature !== signature) {
            bookingAttemptRef.current = { signature, key: crypto.randomUUID() };
        }
        bookingInFlightRef.current = true;
        setLoading(true);
        try {
            const { data } = await axiosClient.post('/appointments', payload, {
                timeout: 15000,
                headers: { 'Idempotency-Key': bookingAttemptRef.current.key }
            });
            if (data.status === 'PENDING_PAYMENT') {
                navigate(paymentPath(data.id), { state: { appointment: data } });
                return;
            }
            toast.success('Đã đặt lịch khám. Theo dõi trạng thái trong Lịch sử khám.');
            navigate('/patient/history');
        } catch (err) {
            if (['QUOTE_CHANGED', 'QUOTE_REQUIRED'].includes(err.response?.data?.code)) retryQuote();
            // 2. Bắt lỗi 401 (Hết hạn token) hoặc 403 (Không có quyền)
            if (err.response?.status === 401 || err.response?.status === 403) {
                setError('Phiên đăng nhập đã hết hạn hoặc bạn chưa đăng nhập. Vui lòng đăng nhập lại.');
            } else {
                setError(err.response?.data?.message || 'Có lỗi xảy ra khi đặt lịch.');
            }
        } finally {
            bookingInFlightRef.current = false;
            setLoading(false);
        }
    };

    const retryOptions = (key, clear, start) => {
        clear('');
        start(true);
        setRetry(current => ({ ...current, [key]: current[key] + 1 }));
    };
    const changeSpecialty = (value) => {
        setSelectedSpec(value);
        setSelectedDoctor('');
        setSelectedSlot(null);
        setDoctors([]);
        setSlots([]);
        setLoadingDoctors(Boolean(value || urlSearch));
        setLoadingSlots(false);
        setDoctorError('');
        setSlotError('');
        setError('');
    };
    const changeSlotCriteria = (doctor, date) => {
        setSelectedDoctor(doctor);
        setSelectedDate(date);
        setSelectedSlot(null);
        setSlots([]);
        setError('');
        setSlotError('');
        setLoadingSlots(Boolean(doctor && date));
    };

    return (
        <div className="mc-premium-page mc-booking-page max-w-6xl mx-auto p-4 md:p-8">
            <nav className="flex flex-wrap gap-2 mb-4 text-sm" aria-label="Đường dẫn">
                <Link to="/" className="text-blue-700">Trang chủ</Link>
                <span aria-hidden="true">/</span><span aria-current="page">Đặt lịch khám</span>
            </nav>
            <header className="mc-premium-heading">
                <h1 className="text-3xl font-extrabold">Đặt lịch khám</h1>
                <p className="mt-2 text-slate-600">Chọn bác sĩ và khung giờ còn trống để gửi yêu cầu đặt lịch.</p>
            </header>
            <form className="mc-booking-layout" onSubmit={event => { event.preventDefault(); handleBook(); }}>
                <section className="mc-panel space-y-4" aria-labelledby="booking-doctor-title">
                    <h2 id="booking-doctor-title" className="text-xl font-bold">Bác sĩ và ngày khám</h2>
                    <label className="mc-form-field">Chuyên khoa
                        <select value={selectedSpec} disabled={loading || loadingSpecialties} onChange={event => changeSpecialty(event.target.value)}>
                            <option value="">{loadingSpecialties ? 'Đang tải chuyên khoa…' : 'Chọn chuyên khoa'}</option>
                            {specialties.map(specialty => <option key={specialty.id} value={specialty.id}>{specialty.name}</option>)}
                        </select>
                    </label>
                    {specialtyError && <ClinicNotice tone="error">{specialtyError} <button type="button" className="underline" onClick={() => retryOptions('specialties', setSpecialtyError, setLoadingSpecialties)}>Thử lại</button></ClinicNotice>}
                    <label className="mc-form-field">Bác sĩ
                        <select value={selectedDoctor} disabled={loading || loadingDoctors || !selectedSpec}
                            onChange={event => changeSlotCriteria(event.target.value, selectedDate)}>
                            <option value="">{loadingDoctors ? 'Đang tải bác sĩ…' : selectedSpec ? 'Chọn bác sĩ' : 'Chọn chuyên khoa trước'}</option>
                            {doctors.map(doctor => <option key={doctor.id} value={doctor.id}>{doctor.fullName}{doctor.degree ? ' – ' + doctor.degree : ''}</option>)}
                        </select>
                    </label>
                    {doctorError && <ClinicNotice tone="error">{doctorError} <button type="button" className="underline" onClick={() => retryOptions('doctors', setDoctorError, setLoadingDoctors)}>Thử lại</button></ClinicNotice>}
                    <label className="mc-form-field">Ngày khám
                        <input type="date" required value={selectedDate} disabled={loading}
                            min={new Date().toISOString().slice(0, 10)}
                            onChange={event => changeSlotCriteria(selectedDoctor, event.target.value)} />
                    </label>
                </section>
                <section className="mc-panel space-y-5" aria-labelledby="booking-slot-title">
                    <h2 id="booking-slot-title" className="text-xl font-bold">Khung giờ khám</h2>
                    {loadingSlots ? <PageSkeleton compact label="Đang tải khung giờ…" /> : slotError ? (
                        <ClinicNotice tone="error">{slotError} <button type="button" className="underline" onClick={() => retryOptions('slots', setSlotError, setLoadingSlots)}>Thử lại</button></ClinicNotice>
                    ) : !selectedDoctor || !selectedDate ? (
                        <ClinicEmptyState title="Chọn bác sĩ và ngày khám để xem khung giờ." />
                    ) : slots.length === 0 ? (
                        <ClinicEmptyState title="Ngày này không còn khung giờ trống.">Hãy chọn ngày hoặc bác sĩ khác.</ClinicEmptyState>
                    ) : (
                        <div className="mc-booking-slots" role="group" aria-label="Khung giờ còn trống">
                            {slots.map(slot => (
                                <button key={slot.id} type="button" className="mc-slot" aria-pressed={selectedSlot?.id === slot.id} disabled={loading}
                                    onClick={() => { setQuoteError(''); setError(''); setSelectedSlot(slot); }}>
                                    {slot.startTime.slice(0, 5)}
                                </button>
                            ))}
                        </div>
                    )}
                    <label className="mc-form-field">Lý do khám
                        <textarea rows={3} placeholder="Mô tả ngắn gọn lý do khám" value={reason} disabled={loading}
                            onChange={event => setReason(event.target.value)} />
                    </label>
                </section>
                <section className="mc-panel mc-booking-summary space-y-3" aria-label="Tóm tắt lịch khám">
                    {selectedSlot && <p className="font-semibold">Giờ {selectedSlot.startTime.slice(0, 5)} · {selectedDate.split('-').reverse().join('/')}</p>}
                    {slotId && <div className="space-y-2 text-sm" aria-live="polite">
                        {activeQuote?.required && <>
                            <p className="mc-booking-quote">Đặt cọc {money(activeQuote.amountVnd, activeQuote.currency)} · Giữ chỗ {activeQuote.holdSeconds / 60} phút</p>
                            <p>Bác sĩ cần xác nhận sau khi hệ thống ghi nhận thanh toán. Hủy hợp lệ, bác sĩ từ chối hoặc hết hạn xác nhận được hoàn toàn bộ khoản cọc. Vắng mặt không được hoàn cọc.</p>
                        </>}
                        {!activeQuote && (quoteError ? <ClinicNotice tone="error">{quoteError} <button type="button" className="underline" onClick={retryQuote}>Thử lại báo giá</button></ClinicNotice>
                            : <PageSkeleton compact label="Đang lấy báo giá…" />)}
                    </div>}
                    {error && <ClinicNotice tone="error">
                        {error} {(error.includes('đăng nhập') || error.includes('Phiên')) && <Link to="/login" className="underline">Đăng nhập ngay</Link>}
                    </ClinicNotice>}
                    <button type="submit" className="mc-button" disabled={loading || !activeQuote}>
                        {loading ? 'Đang xử lý…' : 'Xác nhận đặt lịch'}
                    </button>
                </section>
            </form>
        </div>
    );
}
