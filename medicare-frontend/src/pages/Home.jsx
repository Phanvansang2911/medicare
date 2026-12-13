import { Link, useNavigate } from 'react-router-dom';
import { useState, useEffect } from 'react';
import axiosClient from '../api/axiosClient';

export default function Home() {
    const navigate = useNavigate();
    const userStr = localStorage.getItem('user');
    const user = userStr ? JSON.parse(userStr) : null;

    const isPatient = !user || user?.role === 'PATIENT';
    const isDoctor = user?.role === 'DOCTOR';
    const isAdmin = user?.role === 'ADMIN';

    // --- STATE CHO PATIENT ---
    const [searchKeyword, setSearchKeyword] = useState('');
    const [specialtiesList, setSpecialtiesList] = useState([]);
    const [selectedSpecialtyFilter, setSelectedSpecialtyFilter] = useState('');
    const [featuredDoctors, setFeaturedDoctors] = useState([]);
    const [allDoctors, setAllDoctors] = useState(null);
    const [patientSummary, setPatientSummary] = useState({
        loading: true,
        error: false,
        upcoming: null,
        pending: null,
        completed: null,
        next: null
    });

    // --- STATE CHO DOCTOR DASHBOARD ---
    const [doctorData, setDoctorData] = useState({
        totalToday: 0,
        pending: 0,
        schedules: [],
        upcoming: [],
        notifications: []
    });

    useEffect(() => {
        if (isPatient) {
            // Lấy danh sách bác sĩ tiêu biểu (code cũ)
            axiosClient.get('/doctors')
                .then(res => {
                    const doctors = res.data.filter(doc => doc.active !== false);
                    setAllDoctors(doctors);
                    setFeaturedDoctors(doctors.slice(0, 3));
                })
                .catch(err => console.error("Lỗi tải bác sĩ", err));

            // LẤY DANH SÁCH CHUYÊN KHOA CHO BỘ LỌC
            axiosClient.get('/specialties')
                .then(res => setSpecialtiesList(res.data))
                .catch(err => console.error("Lỗi tải chuyên khoa", err));
        }

        if (isDoctor) {
            const today = new Date().toISOString().split('T')[0];

            // 1. Lấy lịch hẹn hôm nay
            axiosClient.get(`/doctor/appointments?date=${today}`)
                .then(res => {
                    const appts = res.data || [];
                    setDoctorData(prev => ({
                        ...prev,
                        totalToday: appts.length,
                        pending: appts.filter(a => a.status === 'PENDING').length,
                        upcoming: appts.slice(0, 5)
                    }));
                }).catch(console.error);

            // 2. Lấy danh sách ca làm việc
            axiosClient.get('/doctor/schedules')
                .then(res => {
                    setDoctorData(prev => ({ ...prev, schedules: res.data }));
                }).catch(console.error);

            // 3. Lấy thông báo gần đây
            axiosClient.get('/notifications?page=0&size=5')
                .then(res => {
                    setDoctorData(prev => ({ ...prev, notifications: res.data.content || [] }));
                }).catch(console.error);
        }
    }, [isPatient, isDoctor]);

    // --- XỬ LÝ TÌM KIẾM & TRIỆU CHỨNG (PATIENT) ---
    const patientId = user?.id ?? user?.email ?? null;
    const signedInPatient = user?.role === 'PATIENT';
    useEffect(() => {
        if (!signedInPatient) return;
        const controller = new AbortController();
        const loadPatientSummary = async () => {
            setPatientSummary({
                loading: true,
                error: false,
                upcoming: null,
                pending: null,
                completed: null,
                next: null
            });
            try {
                const appointments = [];
                let page = 0;
                let totalPages = 1;
                do {
                    const { data } = await axiosClient.get(
                        '/appointments/me',
                        {
                            params: { page, size: 50 },
                            signal: controller.signal
                        }
                    );
                    if (!Array.isArray(data.content)
                        || !Number.isInteger(data.totalPages)) {
                        throw new Error('Invalid appointment page');
                    }
                    appointments.push(...data.content);
                    totalPages = data.totalPages;
                    page += 1;
                } while (
                    page < totalPages
                    && !controller.signal.aborted
                );
                if (controller.signal.aborted) return;
                const uniqueAppointments = [
                    ...new Map(
                        appointments.map(item => [item.id, item])
                    ).values()
                ];
                const dateOf = item => new Date(
                    `${item.slotDate}T${item.startTime}`
                ).getTime();
                const now = Date.now();
                const upcoming = uniqueAppointments
                    .filter(item =>
                        ['PENDING', 'CONFIRMED'].includes(item.status)
                        && dateOf(item) >= now
                    )
                    .sort((a, b) => dateOf(a) - dateOf(b));
                setPatientSummary({
                    loading: false,
                    error: false,
                    upcoming: upcoming.length,
                    pending: uniqueAppointments.filter(
                        item => item.status === 'PENDING'
                    ).length,
                    completed: uniqueAppointments.filter(
                        item => item.status === 'COMPLETED'
                    ).length,
                    next: upcoming[0] || null
                });
            } catch (error) {
                if (controller.signal.aborted) return;
                console.error('Cannot load patient summary', error);
                setPatientSummary({
                    loading: false,
                    error: true,
                    upcoming: null,
                    pending: null,
                    completed: null,
                    next: null
                });
            }
        };
        loadPatientSummary();
        return () => controller.abort();
    }, [signedInPatient, patientId]);
    const handleSearch = (e) => {
        e.preventDefault();
        const params = new URLSearchParams();
        if (selectedSpecialtyFilter) params.append('specialtyId', selectedSpecialtyFilter);
        if (searchKeyword.trim()) params.append('search', searchKeyword.trim());

        // Nếu có bất kỳ bộ lọc nào thì mới chuyển trang kèm params
        if (params.toString()) {
            navigate(`/patient?${params.toString()}`);
        } else {
            navigate(`/patient`); // Nếu không nhập gì thì vào trang đặt lịch mặc định
        }
    };





    // ================= GIAO DIỆN BÁC SĨ (DASHBOARD) =================
    if (isDoctor) {
        const todayStr = new Date().toLocaleDateString('vi-VN', { weekday: 'long', year: 'numeric', month: 'long', day: 'numeric' });

        return (
            <div className="min-h-[calc(100vh-64px)] bg-[#F8FAFC] pb-20">

                {/* HEADER BACKGROUND */}
                <div className="bg-gradient-to-r from-blue-700 to-cyan-600 pb-24 pt-12 px-4">
                    <div className="max-w-7xl mx-auto flex flex-col md:flex-row justify-between items-start md:items-center">
                        <div>
                            <h1 className="text-3xl md:text-4xl font-extrabold text-white">Chào buổi sáng, {user.fullName}!</h1>
                            <p className="text-blue-100 mt-2 text-lg flex items-center">
                                <svg className="w-5 h-5 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z"></path></svg>
                                Hôm nay là {todayStr}
                            </p>
                        </div>
                        <Link to="/doctor/schedules" className="mt-6 md:mt-0 bg-white text-blue-700 px-6 py-3 rounded-xl font-bold hover:bg-blue-50 shadow-lg transition-all flex items-center">
                            <svg className="w-5 h-5 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M12 6v6m0 0v6m0-6h6m-6 0H6"></path></svg>
                            Quản lý ca làm việc
                        </Link>
                    </div>
                </div>

                <div className="max-w-7xl mx-auto px-4 -mt-16">

                    {/* STATS GRID */}
                    <div className="grid grid-cols-1 md:grid-cols-3 gap-6 mb-8">
                        <div className="bg-white p-6 rounded-3xl shadow-xl border border-gray-100 relative overflow-hidden">
                            <div className="absolute right-0 top-0 w-24 h-24 bg-blue-50 rounded-bl-full -z-10"></div>
                            <p className="text-gray-500 font-bold mb-1 uppercase tracking-wider text-sm">Lịch hẹn hôm nay</p>
                            <div className="flex items-end space-x-3">
                                <h2 className="text-5xl font-extrabold text-blue-600">{doctorData.totalToday}</h2>
                                <span className="text-gray-400 font-medium mb-1">bệnh nhân</span>
                            </div>
                        </div>

                        <div className="bg-white p-6 rounded-3xl shadow-xl border border-gray-100 relative overflow-hidden">
                            <div className="absolute right-0 top-0 w-24 h-24 bg-orange-50 rounded-bl-full -z-10"></div>
                            <p className="text-gray-500 font-bold mb-1 uppercase tracking-wider text-sm">Chờ xác nhận</p>
                            <div className="flex items-end space-x-3">
                                <h2 className="text-5xl font-extrabold text-orange-500">{doctorData.pending}</h2>
                                <span className="text-gray-400 font-medium mb-1">cần xử lý</span>
                            </div>
                        </div>

                        <div className="bg-white p-6 rounded-3xl shadow-xl border border-gray-100 relative overflow-hidden">
                            <div className="absolute right-0 top-0 w-24 h-24 bg-green-50 rounded-bl-full -z-10"></div>
                            <p className="text-gray-500 font-bold mb-1 uppercase tracking-wider text-sm">Ca làm việc</p>
                            <div className="flex items-end space-x-3">
                                <h2 className="text-5xl font-extrabold text-green-500">{doctorData.schedules.length}</h2>
                                <span className="text-gray-400 font-medium mb-1">trong tuần</span>
                            </div>
                        </div>
                    </div>

                    <div className="grid grid-cols-1 lg:grid-cols-3 gap-8">

                        {/* CỘT TRÁI: LỊCH HẸN & CA LÀM VIỆC */}
                        <div className="lg:col-span-2 space-y-8">

                            {/* LỊCH KHÁM SẮP TỚI */}
                            <div className="bg-white rounded-3xl shadow-sm border border-gray-100 p-8">
                                <div className="flex justify-between items-center mb-6">
                                    <h3 className="text-2xl font-bold text-gray-800">Lịch khám sắp tới</h3>
                                    <Link to="/doctor" className="text-blue-600 font-semibold hover:underline">Xem tất cả</Link>
                                </div>

                                {doctorData.upcoming.length === 0 ? (
                                    <div className="text-center py-16 bg-gray-50 rounded-2xl border-2 border-dashed border-gray-200">
                                        <svg className="w-16 h-16 text-gray-300 mx-auto mb-4" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="1.5" d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z"></path></svg>
                                        <p className="text-gray-500 font-medium text-lg">Hôm nay bạn không có lịch hẹn nào.</p>
                                        <p className="text-gray-400 text-sm mt-1">Hãy kiểm tra lại vào ngày mai nhé!</p>
                                    </div>
                                ) : (
                                    <div className="space-y-4">
                                        {doctorData.upcoming.map((appt) => (
                                            <div key={appt.id} className="flex items-center justify-between p-4 bg-white rounded-2xl border border-gray-100 shadow-sm hover:shadow-md transition-shadow">
                                                <div className="flex items-center space-x-4">
                                                    <div className="w-12 h-12 rounded-full bg-blue-100 text-blue-600 flex items-center justify-center font-bold text-xl">
                                                        {appt.patientName.charAt(0)}
                                                    </div>
                                                    <div>
                                                        <p className="font-bold text-gray-800 text-lg">{appt.patientName}</p>
                                                        <p className="text-sm text-gray-500 line-clamp-1">{appt.reason}</p>
                                                    </div>
                                                </div>
                                                <div className="text-right flex items-center space-x-4">
                                                    <div>
                                                        <p className="font-extrabold text-blue-600 text-lg">{appt.startTime.substring(0,5)}</p>
                                                        <span className={`text-xs font-bold px-2 py-1 rounded-md ${
                                                            appt.status === 'PENDING' ? 'bg-yellow-100 text-yellow-700' : 'bg-green-100 text-green-700'
                                                        }`}>
                              {appt.status === 'PENDING' ? 'Chờ duyệt' : 'Đã duyệt'}
                            </span>
                                                    </div>
                                                    <Link to="/doctor" className="p-2 bg-gray-50 text-gray-500 rounded-full hover:bg-blue-50 hover:text-blue-600 transition-colors">
                                                        <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M9 5l7 7-7 7"></path></svg>
                                                    </Link>
                                                </div>
                                            </div>
                                        ))}
                                    </div>
                                )}
                            </div>

                            {/* CA LÀM VIỆC SẮP TỚI */}
                            <div className="bg-white rounded-3xl shadow-sm border border-gray-100 p-8">
                                <h3 className="text-2xl font-bold text-gray-800 mb-6">Ca làm việc của bạn</h3>
                                {doctorData.schedules.length === 0 ? (
                                    <p className="text-gray-500 italic">Bạn chưa đăng ký ca làm việc nào.</p>
                                ) : (
                                    <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
                                        {doctorData.schedules.slice(0, 4).map(sch => (
                                            <div key={sch.id} className="bg-gradient-to-br from-cyan-50 to-blue-50 border border-blue-100 p-4 rounded-2xl">
                                                <p className="text-sm text-blue-600 font-bold mb-1">
                                                    Thứ {sch.dayOfWeek === 7 ? 'CN' : sch.dayOfWeek + 1}
                                                </p>
                                                <p className="font-extrabold text-gray-800 text-lg">
                                                    {sch.startTime.substring(0, 5)} - {sch.endTime.substring(0, 5)}
                                                </p>
                                            </div>
                                        ))}
                                    </div>
                                )}
                            </div>

                        </div>

                        {/* CỘT PHẢI: THÔNG BÁO & LỐI TẮT */}
                        <div className="lg:col-span-1 space-y-8">

                            {/* THÔNG BÁO */}
                            <div className="bg-white rounded-3xl shadow-sm border border-gray-100 p-6">
                                <h3 className="text-xl font-bold text-gray-800 mb-4 flex items-center">
                                    <svg className="w-6 h-6 mr-2 text-orange-500" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M15 17h5l-1.405-1.405A2.032 2.032 0 0118 14.158V11a6.002 6.002 0 00-4-5.659V5a2 2 0 10-4 0v.341C7.67 6.165 6 8.388 6 11v3.159c0 .538-.214 1.055-.595 1.436L4 17h5m6 0v1a3 3 0 11-6 0v-1m6 0H9"></path></svg>
                                    Thông báo mới
                                </h3>
                                <div className="space-y-4">
                                    {doctorData.notifications.length === 0 ? (
                                        <p className="text-sm text-gray-500 text-center py-4">Không có thông báo nào.</p>
                                    ) : (
                                        doctorData.notifications.map(notif => (
                                            <div key={notif.id} className="p-3 bg-gray-50 rounded-xl border border-gray-100">
                                                <p className="font-bold text-gray-800 text-sm">{notif.title}</p>
                                                <p className="text-xs text-gray-500 mt-1 line-clamp-2">{notif.content}</p>
                                            </div>
                                        ))
                                    )}
                                </div>
                            </div>

                            {/* LỐI TẮT NHANH */}
                            <div className="bg-white rounded-3xl shadow-sm border border-gray-100 p-6">
                                <h3 className="text-xl font-bold text-gray-800 mb-4">Lối tắt nhanh</h3>
                                <div className="space-y-3">
                                    <Link to="/doctor" className="flex items-center p-3 rounded-xl hover:bg-blue-50 transition-colors group">
                                        <div className="w-10 h-10 bg-blue-100 text-blue-600 rounded-lg flex items-center justify-center mr-3 group-hover:scale-110 transition-transform">
                                            <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2"></path></svg>
                                        </div>
                                        <div>
                                            <p className="font-bold text-gray-800">Quản lý lịch hẹn</p>
                                            <p className="text-xs text-gray-500">Duyệt và hoàn thành khám</p>
                                        </div>
                                    </Link>
                                    <Link to="/profile" className="flex items-center p-3 rounded-xl hover:bg-green-50 transition-colors group">
                                        <div className="w-10 h-10 bg-green-100 text-green-600 rounded-lg flex items-center justify-center mr-3 group-hover:scale-110 transition-transform">
                                            <svg className="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z"></path></svg>
                                        </div>
                                        <div>
                                            <p className="font-bold text-gray-800">Hồ sơ cá nhân</p>
                                            <p className="text-xs text-gray-500">Cập nhật thông tin bác sĩ</p>
                                        </div>
                                    </Link>
                                </div>
                            </div>

                        </div>
                    </div>
                </div>
            </div>
        );
    }

    // ================= GIAO DIỆN ADMIN =================
    if (isAdmin) {
        return (
            <div className="min-h-[calc(100vh-64px)] bg-[#0B1120] text-white pt-20 pb-20">
                <div className="max-w-5xl mx-auto px-4 relative z-10 text-center">
                    <div className="inline-flex items-center px-4 py-1.5 rounded-full bg-purple-500/10 border border-purple-500/20 text-purple-400 text-sm font-semibold mb-6">
                        Hệ thống Quản trị MediCare
                    </div>
                    <h1 className="text-4xl md:text-6xl font-extrabold leading-tight mb-6">
                        Chào mừng trở lại, <br />
                        <span className="text-transparent bg-clip-text bg-gradient-to-r from-purple-400 to-pink-400">
              {user.fullName}!
            </span>
                    </h1>
                    <p className="text-lg text-gray-400 mb-12 max-w-2xl mx-auto">
                        Truy cập bảng điều khiển để xem thống kê và quản lý toàn bộ hệ thống phòng khám.
                    </p>
                    <Link to="/admin" className="inline-flex items-center bg-purple-600 text-white px-10 py-4 rounded-2xl font-bold text-lg hover:bg-purple-700 shadow-lg shadow-purple-600/30 transition-all">
                        Vào trang Quản trị
                        <svg className="w-6 h-6 ml-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M14 5l7 7m0 0l-7 7m7-7H3"></path></svg>
                    </Link>
                </div>
            </div>
        );
    }

    // ================= PATIENT OVERVIEW =================
    const bookingPath = user ? '/patient' : '/login';
    const assistantPath = user ? '/ai-assistant' : '/login';
    const specialtyVisual = (name) => {
        const normalized = (name || '')
            .toLowerCase()
            .normalize('NFD')
            .replace(/[\u0300-\u036f]/g, '')
            .replace(/đ/g, 'd');
        if (normalized.includes('nhi')) {
            return {
                color: 'text-teal-600 bg-teal-50',
                path: 'M9 12h.01M15 12h.01M10 16c1.3 1 2.7 1 4 0M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16ZM12 4c3 0 3 4 0 4'
            };
        }
        if (normalized.includes('da lieu')) {
            return {
                color: 'text-violet-600 bg-violet-50',
                path: 'M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11ZM12 8v7M8.5 11.5h7'
            };
        }
        if (normalized.includes('tai mui hong')) {
            return {
                color: 'text-amber-600 bg-amber-50',
                path: 'M6 9a6 6 0 1 1 12 0c0 5-5 6-5 10a3 3 0 0 1-6 0M9 9a3 3 0 0 1 6 0c0 2-3 3-3 5'
            };
        }
        return {
            color: 'text-blue-600 bg-blue-50',
            path: 'M5 3v7a5 5 0 0 0 10 0V3M3 3h4M13 3h4M10 15v2a5 5 0 0 0 10 0v-3M20 14a2 2 0 1 0 0-4 2 2 0 0 0 0 4'
        };
    };
    const steps = [
        {
            number: '01',
            title: 'Chọn bác sĩ',
            description: 'Tìm kiếm bác sĩ theo tên hoặc chuyên khoa phù hợp.'
        },
        {
            number: '02',
            title: 'Đặt lịch hẹn',
            description: 'Lựa chọn khung giờ còn trống và gửi yêu cầu đặt lịch.'
        },
        {
            number: '03',
            title: 'Đến phòng khám',
            description: 'Theo dõi trạng thái lịch hẹn và đến khám đúng giờ.'
        }
    ];

    if (user?.role === 'RECEPTIONIST') {
        return (
            <div className="min-h-[70vh] bg-slate-50 px-6 py-20">
                <div className="mx-auto max-w-3xl rounded-3xl border border-slate-200 bg-white p-8 md:p-12">
                    <p className="text-sm font-bold text-blue-600">
                        MEDICARE WORKSPACE
                    </p>
                    <h1 className="mt-4 text-3xl font-bold text-slate-900">
                        Chào mừng, {user.fullName}
                    </h1>
                    <p className="mt-3 text-slate-500">
                        Truy cập khu vực tiếp nhận để quản lý lịch hẹn.
                    </p>
                    <Link
                        to="/reception"
                        className="mt-8 inline-flex rounded-xl bg-blue-600 px-6 py-3 font-semibold text-white"
                    >
                        Vào trang tiếp nhận
                    </Link>
                </div>
            </div>
        );
    }
    return (
        <div className="min-h-screen bg-[#F5F8FC] text-slate-900">
            {/* HERO */}
            <section className="relative bg-[#101F3A] text-white">
                <div className="pointer-events-none absolute inset-0 overflow-hidden">
                    <div className="absolute -right-32 -top-32 h-[500px] w-[500px] rounded-full bg-blue-500/15 blur-[100px]" />
                    <div className="absolute bottom-0 left-0 h-64 w-64 rounded-full bg-cyan-400/10 blur-[100px]" />
                </div>
                <div className="relative mx-auto max-w-7xl px-5 pb-8 pt-8 sm:px-8 lg:pb-10 lg:pt-12">
                    <div className="grid items-center gap-10 lg:grid-cols-2">
                        <div>
                            <div className="inline-flex items-center gap-2 rounded-full border border-cyan-300/20 bg-cyan-300/10 px-4 py-2 text-xs font-semibold tracking-wide text-cyan-200">
                                <span className="h-2 w-2 rounded-full bg-cyan-300" />
                                HỆ THỐNG Y TẾ THÔNG MINH
                            </div>
                            <h1 className="mt-4 text-3xl font-bold leading-tight tracking-tight sm:text-4xl lg:text-5xl">
                                Chăm sóc sức khỏe
                                <span className="mt-2 block text-cyan-300">
                                    chủ động hơn.
                                </span>
                            </h1>
                            <p className="mt-4 max-w-xl text-base leading-relaxed text-slate-300 sm:text-lg">
                                Kết nối với đội ngũ bác sĩ, đặt lịch khám
                                trực tuyến và quản lý lịch hẹn thuận tiện
                                trên nền tảng MediCare.
                            </p>
                            <div className="mt-6 flex flex-col gap-3 sm:flex-row">
                                <Link
                                    to={bookingPath}
                                    className="inline-flex min-h-12 items-center justify-center gap-3 rounded-xl bg-blue-600 px-6 py-3 font-bold text-white transition-colors hover:bg-blue-500"
                                >
                                    <svg className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24" aria-hidden="true">
                                        <rect x="3" y="5" width="18" height="16" rx="2" />
                                        <path d="M16 3v4M8 3v4M3 10h18M12 13v5M9.5 15.5h5" />
                                    </svg>
                                    Đặt lịch khám
                                </Link>
                                <Link
                                    to={assistantPath}
                                    className="inline-flex min-h-12 items-center justify-center gap-3 rounded-xl border border-white/25 bg-white/5 px-6 py-3 font-semibold text-white transition-colors hover:bg-white/10"
                                >
                                    <svg className="h-5 w-5 text-cyan-300" fill="none" stroke="currentColor" strokeWidth="1.8" viewBox="0 0 24 24" aria-hidden="true">
                                        <path d="m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5L12 3Z" />
                                    </svg>
                                    Trợ lý AI MediCare
                                </Link>
                            </div>
                        </div>
                        <div className="rounded-3xl border border-white/10 bg-white/5 p-5 shadow-xl backdrop-blur-sm sm:p-7">
                            <div className="mb-6 flex items-center gap-4">
                                <div className="flex h-14 w-14 shrink-0 items-center justify-center rounded-2xl bg-cyan-400/15 text-cyan-300">
                                    <svg className="h-8 w-8" fill="none" stroke="currentColor" strokeWidth="1.8" viewBox="0 0 24 24" aria-hidden="true">
                                        <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z" />
                                        <path d="M3 12h5l2-4 4 8 2-4h5" />
                                    </svg>
                                </div>
                                <div>
                                    <h2 className="text-xl font-bold">
                                        {isPatient && user ? `Xin chào, ${user.fullName}` : 'MediCare Care'}
                                    </h2>
                                    <p className="mt-1 text-sm text-slate-300">
                                        Sức khỏe của bạn, sự quan tâm của chúng tôi.
                                    </p>
                                </div>
                            </div>
                                                        {signedInPatient ? (
                                <>
                                    <div className="grid grid-cols-3 gap-3">
                                        {[
                                            {
                                                title: 'Sắp tới',
                                                value: patientSummary.upcoming,
                                                color: 'text-cyan-300'
                                            },
                                            {
                                                title: 'Chờ xác nhận',
                                                value: patientSummary.pending,
                                                color: 'text-amber-300'
                                            },
                                            {
                                                title: 'Đã khám',
                                                value: patientSummary.completed,
                                                color: 'text-emerald-300'
                                            }
                                        ].map(stat => (
                                            <div
                                                key={stat.title}
                                                className="rounded-xl border border-white/10 bg-white/5 p-3 sm:p-4"
                                            >
                                                <p className={`text-2xl font-bold sm:text-3xl ${stat.color}`}>
                                                    {patientSummary.loading
                                                        ? '...'
                                                        : stat.value ?? '—'}
                                                </p>
                                                <p className="mt-2 text-xs leading-snug text-slate-300">
                                                    {stat.title}
                                                </p>
                                            </div>
                                        ))}
                                    </div>
                                    <div className="mt-4 rounded-xl border border-white/10 bg-white/5 p-4">
                                        <p className="text-xs font-semibold uppercase tracking-wide text-blue-200">
                                            Lịch khám tiếp theo
                                        </p>
                                        {patientSummary.loading ? (
                                            <p className="mt-2 text-sm text-slate-300">
                                                Đang tải lịch khám...
                                            </p>
                                        ) : patientSummary.error ? (
                                            <p className="mt-2 text-sm text-amber-200">
                                                Chưa thể tải thông tin lịch khám.
                                            </p>
                                        ) : patientSummary.next ? (
                                            <>
                                                <p className="mt-2 font-bold text-white">
                                                    {patientSummary.next.doctorName}
                                                </p>
                                                <p className="mt-1 text-sm text-slate-300">
                                                    {patientSummary.next.specialtyName}
                                                </p>
                                                <p className="mt-3 text-sm font-medium text-cyan-200">
                                                    {patientSummary.next.startTime?.slice(0, 5)}
                                                    {' • '}
                                                    {patientSummary.next.slotDate?.split('-').reverse().join('/')}
                                                </p>
                                            </>
                                        ) : (
                                            <p className="mt-2 text-sm text-slate-300">
                                                Bạn chưa có lịch khám sắp tới.
                                            </p>
                                        )}
                                    </div>
                                    <Link
                                        to="/patient/history"
                                        className="mt-5 inline-flex text-sm font-semibold text-blue-200 hover:text-white"
                                    >
                                        Xem toàn bộ lịch khám &rarr;
                                    </Link>
                                </>
                            ) : (
                                <div className="rounded-xl border border-white/10 bg-white/5 p-5">
                                    <h3 className="font-bold text-white">
                                        Quản lý lịch khám của bạn
                                    </h3>
                                    <p className="mt-2 text-sm leading-relaxed text-slate-300">
                                        Đăng nhập để đặt lịch, theo dõi lịch hẹn
                                        và sử dụng trợ lý AI MediCare.
                                    </p>
                                    <Link
                                        to="/login"
                                        className="mt-4 inline-flex rounded-lg bg-blue-600 px-5 py-2 text-sm font-semibold text-white"
                                    >
                                        Đăng nhập
                                    </Link>
                                </div>
                            )}
                        </div>
                    </div>
                    {/* DOCTOR SEARCH */}
                    <form
                        onSubmit={handleSearch}
                        className="mt-7 grid gap-4 rounded-2xl bg-white p-4 text-slate-900 shadow-xl md:grid-cols-[1fr_1.5fr_auto] md:items-end"
                    >
                        <div>
                            <label htmlFor="home-specialty" className="mb-2 block text-sm font-semibold text-slate-600">
                                Chuyên khoa
                            </label>
                            <select
                                id="home-specialty"
                                value={selectedSpecialtyFilter}
                                onChange={(event) => setSelectedSpecialtyFilter(event.target.value)}
                                className="h-12 w-full rounded-xl border border-slate-200 bg-slate-50 px-4 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
                            >
                                <option value="">Tất cả khoa</option>
                                {specialtiesList.map((specialty) => (
                                    <option key={specialty.id} value={specialty.id}>
                                        {specialty.name}
                                    </option>
                                ))}
                            </select>
                        </div>
                        <div>
                            <label htmlFor="home-doctor-search" className="mb-2 block text-sm font-semibold text-slate-600">
                                Tìm kiếm bác sĩ
                            </label>
                            <input
                                id="home-doctor-search"
                                type="text"
                                placeholder="Nhập tên bác sĩ..."
                                value={searchKeyword}
                                onChange={(event) => setSearchKeyword(event.target.value)}
                                className="h-12 w-full rounded-xl border border-slate-200 bg-slate-50 px-4 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
                            />
                        </div>
                        <button
                            type="submit"
                            className="inline-flex h-12 items-center justify-center gap-2 rounded-xl bg-blue-600 px-8 font-semibold text-white transition-colors hover:bg-blue-700"
                        >
                            <svg className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24" aria-hidden="true">
                                <circle cx="11" cy="11" r="7" />
                                <path d="m20 20-4-4" />
                            </svg>
                            Tìm kiếm
                        </button>
                    </form>
                </div>
            </section>
            {/* SPECIALTIES */}
            <section className="mx-auto max-w-7xl px-5 py-8 sm:px-8 lg:py-10">
                <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
                    <div>
                        <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
                            Dịch vụ khám bệnh
                        </p>
                        <h2 className="mt-2 text-3xl font-bold tracking-tight">
                            Khám theo chuyên khoa
                        </h2>
                        <p className="mt-3 text-slate-500">
                            Lựa chọn chuyên khoa phù hợp với nhu cầu của bạn.
                        </p>
                    </div>
                    <Link
                        to={bookingPath}
                        className="text-sm font-semibold text-blue-600 hover:underline"
                    >
                        Xem tất cả chuyên khoa &rarr;
                    </Link>
                </div>
                {specialtiesList.length > 0 ? (
                    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
                        {specialtiesList.map((specialty) => (
                            <Link
                                key={specialty.id}
                                to={`/patient?specialtyId=${encodeURIComponent(specialty.id)}`}
                                className="group flex h-full flex-col rounded-2xl border border-slate-200 bg-white p-5 shadow-sm transition-all hover:-translate-y-1 hover:border-blue-200 hover:shadow-md"
                            >
                                <div className="mb-4 flex items-center justify-between gap-2">
                                    <div className={`flex h-12 w-12 shrink-0 items-center justify-center rounded-xl ${specialtyVisual(specialty.name).color}`}>
                                        <svg className="h-7 w-7" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" viewBox="0 0 24 24" aria-hidden="true">
                                            <path d={specialtyVisual(specialty.name).path} />
                                        </svg>
                                    </div>
                                    {allDoctors !== null && (
                                        <span className="text-xs font-medium text-slate-500">
                                            {allDoctors.filter(
                                                doc => String(doc.specialtyId) === String(specialty.id)
                                            ).length} bác sĩ
                                        </span>
                                    )}
                                </div>
                                <h3 className="text-lg font-bold text-slate-900">
                                    {specialty.name}
                                </h3>
                                <p className="mb-4 mt-2 text-sm leading-relaxed text-slate-500">
                                    {specialty.description || 'Tra cứu bác sĩ và lịch khám.'}
                                </p>
                                <p className="mt-auto border-t border-slate-100 pt-4 text-sm font-semibold text-blue-600">
                                    Xem bác sĩ &rarr;
                                </p>
                            </Link>
                        ))}
                    </div>
                ) : (
                    <div className="rounded-2xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
                        Danh sách chuyên khoa chưa có dữ liệu hiển thị.
                    </div>
                )}
            </section>
            {/* DOCTORS */}
            <section className="border-y border-slate-200 bg-white">
                <div className="mx-auto max-w-7xl px-5 py-8 sm:px-8 lg:py-10">
                    <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
                        <div>
                            <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
                                Đội ngũ y tế
                            </p>
                            <h2 className="mt-2 text-3xl font-bold tracking-tight">
                                Bác sĩ tại MediCare
                            </h2>
                            <p className="mt-3 text-slate-500">
                                Tìm hiểu thông tin và lựa chọn bác sĩ.
                            </p>
                        </div>
                        <Link
                            to={bookingPath}
                            className="text-sm font-semibold text-blue-600 hover:underline"
                        >
                            Xem tất cả bác sĩ &rarr;
                        </Link>
                    </div>
                    {featuredDoctors.length > 0 ? (
                        <div className="grid gap-5 md:grid-cols-3">
                            {featuredDoctors.map((doc) => (
                                <article
                                    key={doc.id}
                                    className="group flex flex-col rounded-2xl border border-slate-200 bg-white p-5 shadow-sm transition-all hover:border-blue-200 hover:shadow-lg"
                                >
                                    <div className="flex flex-1 items-start gap-4 pb-5">
                                        <div className="flex h-16 w-16 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-100 to-cyan-50 text-xl font-bold text-blue-700">
                                            {doc.fullName?.trim().split(/\s+/).pop()?.slice(0, 2).toUpperCase() || 'BS'}
                                        </div>
                                        <div className="min-w-0 flex-1">
                                            <p className="text-xs font-semibold uppercase tracking-wide text-blue-600">
                                                {doc.specialtyName}
                                            </p>
                                            <h3 className="mt-2 break-words text-lg font-bold leading-snug text-slate-900">
                                                {doc.fullName}
                                            </h3>
                                            <p className="mt-1 text-sm text-slate-500">
                                                {doc.degree || 'Bác sĩ'}
                                            </p>
                                        </div>
                                    </div><Link
                                        to={`/patient?doctorId=${encodeURIComponent(doc.id)}&specialtyId=${encodeURIComponent(doc.specialtyId)}`}
                                        className="mt-auto rounded-xl bg-blue-600 px-4 py-3 text-center text-sm font-semibold text-white transition-colors hover:bg-blue-700"
                                    >
                                        Đặt lịch khám
                                    </Link>
                                </article>
                            ))}
                        </div>
                    ) : (
                        <div className="rounded-2xl border border-slate-200 bg-slate-50 p-8 text-center text-sm text-slate-500">
                            Danh sách bác sĩ chưa có dữ liệu hiển thị.
                        </div>
                    )}
                </div>
            </section>
            {/* BOOKING PROCESS */}
            <section className="mx-auto max-w-7xl px-5 py-8 sm:px-8 lg:py-10">
                <div className="mb-10 text-center">
                    <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
                        Quy trình đơn giản
                    </p>
                    <h2 className="mt-3 text-3xl font-bold tracking-tight">
                        Đặt lịch khám chỉ với 3 bước
                    </h2>
                    <p className="mt-3 text-slate-500">
                        Chủ động lựa chọn thời gian và theo dõi lịch hẹn.
                    </p>
                </div>
                <div className="relative grid gap-6 md:grid-cols-3">
        <div aria-hidden="true" className="pointer-events-none absolute left-[16.7%] right-[16.7%] top-6 hidden border-t-2 border-dashed border-blue-200 md:block" />
                    {steps.map((step) => (
                        <article
                            key={step.number}
                            className="relative px-4 pb-3 text-center"
                        >
                            <div className="relative z-10 mx-auto mb-4 flex h-12 w-12 items-center justify-center rounded-full border-4 border-[#F5F8FC] bg-blue-600 font-bold text-white">
                                {step.number}
                            </div>
                            <h3 className="text-xl font-bold">
                                {step.title}
                            </h3>
                            <p className="mt-3 text-sm leading-relaxed text-slate-500">
                                {step.description}
                            </p>
                        </article>
                    ))}
                </div>
            </section>
            {/* AI CALL TO ACTION */}
            <section className="mx-auto max-w-7xl px-5 pb-10 sm:px-8">
                <div className="flex flex-col items-start justify-between gap-6 rounded-2xl border border-blue-200 bg-gradient-to-r from-blue-50 to-cyan-50 p-6 text-slate-900 md:flex-row md:items-center md:p-8">
                    <div className="max-w-2xl">
                        <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
                            MEDICARE AI ASSISTANT
                        </p>
                        <h2 className="mt-3 text-2xl font-bold md:text-3xl">
                            Bạn cần hỗ trợ thêm?
                        </h2>
                        <p className="mt-3 text-sm leading-relaxed text-slate-600 md:text-base">
                            Tra cứu chuyên khoa, bác sĩ, lịch khám và hướng dẫn
                            sử dụng hệ thống với trợ lý AI MediCare.
                        </p>
                        <p className="mt-3 text-xs text-slate-500">
                            Trợ lý AI không thay thế việc thăm khám của bác sĩ.
                        </p>
                    </div>
                    <Link
                        to={assistantPath}
                        className="inline-flex shrink-0 items-center justify-center rounded-xl bg-blue-600 px-6 py-3 font-bold text-white transition-colors hover:bg-blue-700"
                    >
                        Mở trợ lý AI &rarr;
                    </Link>
                </div>
            </section>
        </div>
    );
}