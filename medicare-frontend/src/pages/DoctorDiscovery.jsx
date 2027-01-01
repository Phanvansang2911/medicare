import {
    DoctorCard,
    SpecialtyCard,
    DoctorAvatar
} from '../components/doctors/DiscoveryCards';
import {
    normalize,
    bookingUrl,
    experienceOf
} from '../utils/doctorDiscovery';
import { useEffect, useState } from 'react';
import {
    Link,
    useParams,
    useSearchParams
} from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import { ClinicEmptyState, ClinicNotice, PageSkeleton } from '../components/ClinicUI';
import './DoctorDiscovery.css';
const panel = 'mc-panel';
const field = 'dd-field';
const primary = 'mc-button';
const secondary = 'mc-button mc-button--secondary';
function DiscoveryHeader({ title, subtitle, parent }) {
    return (
        <header className="dd-hero">
            <div className="dd-hero-content">
                <nav aria-label="Đường dẫn" className="dd-breadcrumb">
                    <Link to="/">Trang chủ</Link>
                    <span aria-hidden="true">/</span>
                    {parent && <><Link to={parent.to}>{parent.label}</Link><span aria-hidden="true">/</span></>}
                    <span aria-current="page">{title}</span>
                </nav>
                <h1>{title}</h1>
                {subtitle && <p>{subtitle}</p>}
            </div>
        </header>
    );
}
export function DoctorDirectory() {
    const { id } = useParams();
    const [params, setParams] = useSearchParams();
    const specialtyId = id || params.get('specialtyId') || '';
    const keyword = params.get('keyword') || '';
    const experience = params.get('experience') || '';
    const sort = params.get('sort') || 'name';
    const [reload, setReload] = useState(0);
    const [data, setData] = useState({
        loading: true,
        error: false,
        doctors: [],
        specialties: []
    });
    useEffect(() => {
        const controller = new AbortController();
        Promise.all([
            axiosClient.get('/specialties', {
                signal: controller.signal
            }),
            axiosClient.get('/doctors', {
                signal: controller.signal
            })
        ]).then(([specialties, doctors]) => {
            if (controller.signal.aborted) return;
            setData({
                loading: false,
                error: false,
                specialties: specialties.data.filter(s => s.active !== false),
                doctors: doctors.data.filter(d => d.active !== false)
            });
        }).catch(() => {
            if (controller.signal.aborted) return;
            setData({
                loading: false,
                error: true,
                specialties: [],
                doctors: []
            });
        });
        return () => controller.abort();
    }, [reload]);
    const changeFilter = (key, value) => {
        const next = new URLSearchParams(params);
        if (value) next.set(key, value);
        else next.delete(key);
        setParams(next, { replace: true });
    };
    const specialty = data.specialties.find(
        s => String(s.id) === specialtyId
    );
    const doctors = data.doctors.filter(d => {
        if (specialtyId && String(d.specialtyId) !== specialtyId) {
            return false;
        }
        if (!normalize(d.fullName).includes(normalize(keyword))) {
            return false;
        }
        const years = experienceOf(d);
        return !experience || (
            years !== null && years >= Number(experience)
        );
    }).sort((a, b) => {
        if (sort === 'experience') {
            return (experienceOf(b) ?? -1) - (experienceOf(a) ?? -1);
        }
        return a.fullName.localeCompare(b.fullName, 'vi');
    });
    return (
        <div className="dd-page">
            <DiscoveryHeader
                title={specialty?.name || 'Tìm bác sĩ phù hợp'}
                subtitle={specialty?.description || 'Khám phá đội ngũ bác sĩ và lựa chọn lịch khám phù hợp với bạn.'}
                parent={id ? { to: '/specialties', label: 'Chuyên khoa' } : null}
            />
            <div className="mx-auto max-w-7xl px-5 py-8 sm:px-8">
                <div className="dd-directory-layout">
                    <aside className={`${panel} dd-filter-panel h-fit`} aria-label="Bộ lọc bác sĩ">
                        <h2 className="text-lg font-bold">Bộ lọc tìm kiếm</h2>
                        <div className="dd-filter-fields">
                        <div>
                            <label htmlFor="doctor-keyword" className="mb-2 block text-sm font-semibold">
                                Tên bác sĩ
                            </label>
                            <input
                                id="doctor-keyword"
                                type="search"
                                className={field}
                                value={keyword}
                                placeholder="Nhập tên bác sĩ..."
                                onChange={e => changeFilter('keyword', e.target.value)}
                            />
                        </div>
                        <div>
                            <label htmlFor="doctor-specialty" className="mb-2 block text-sm font-semibold">
                                Chuyên khoa
                            </label>
                            <select
                                id="doctor-specialty"
                                className={field}
                                disabled={Boolean(id)}
                                value={specialtyId}
                                onChange={e => changeFilter('specialtyId', e.target.value)}
                            >
                                <option value="">Tất cả chuyên khoa</option>
                                {data.specialties.map(s => (
                                    <option key={s.id} value={s.id}>
                                        {s.name}
                                    </option>
                                ))}
                            </select>
                            {id && (
                                <Link className="mt-3 block text-sm text-blue-600" to="/doctors">
                                    Xem tất cả bác sĩ
                                </Link>
                            )}
                        </div>
                        <div>
                            <label htmlFor="doctor-experience" className="mb-2 block text-sm font-semibold">
                                Kinh nghiệm
                            </label>
                            <select
                                id="doctor-experience"
                                className={field}
                                value={experience}
                                onChange={e => changeFilter('experience', e.target.value)}
                            >
                                <option value="">Tất cả kinh nghiệm</option>
                                <option value="5">Từ 5 năm</option>
                                <option value="10">Từ 10 năm</option>
                                <option value="15">Từ 15 năm</option>
                            </select>
                        </div>
                        </div>
                        <button
                            type="button"
                            onClick={() => setParams({})}
                            disabled={!params.size}
                            className={`${secondary} w-full`}
                        >
                            Xóa bộ lọc
                        </button>
                    </aside>
                    <section>
                        <div className="dd-results-bar">
                            <h2 className="text-xl font-bold" aria-live="polite">
                                {data.loading
                                    ? 'Đang tải bác sĩ...'
                                    : data.error
                                        ? 'Danh sách bác sĩ'
                                        : `${doctors.length} bác sĩ phù hợp`}
                            </h2>
                            <select
                                aria-label="Sắp xếp bác sĩ"
                                value={sort}
                                className={`${field} max-w-48`}
                                onChange={e => changeFilter('sort', e.target.value)}
                            >
                                <option value="name">Tên A - Z</option>
                                <option value="experience">Kinh nghiệm</option>
                            </select>
                        </div>
                        {data.loading ? (
                            <PageSkeleton compact label="Đang tải danh sách bác sĩ…" />
                        ) : data.error ? (
                            <ClinicNotice tone="error">Không thể tải danh sách bác sĩ. <button className="underline" type="button"
                                onClick={() => { setData(previous => ({ ...previous, loading: true, error: false })); setReload(value => value + 1); }}>Thử lại</button></ClinicNotice>
                        ) : doctors.length === 0 ? (
                            <ClinicEmptyState title="Không tìm thấy bác sĩ phù hợp">Hãy thử thay đổi tên hoặc bộ lọc tìm kiếm.</ClinicEmptyState>
                        ) : (
                            <div className="dd-doctor-grid">
                                {doctors.map(doctor => (
                                    <DoctorCard key={doctor.id} doctor={doctor} />
                                ))}
                            </div>
                        )}
                    </section>
                </div>
            </div>
        </div>
    );
}
export function DoctorDetail() {
    const { id } = useParams();
    const [result, setResult] = useState({
        id: null,
        doctor: null,
        error: false
    });
    useEffect(() => {
        const controller = new AbortController();
        axiosClient.get(`/doctors/${encodeURIComponent(id)}`, {
            signal: controller.signal
        }).then(({ data }) => {
            if (controller.signal.aborted) return;
            setResult({
                id,
                doctor: data.active !== false ? data : null,
                error: false
            });
        }).catch(() => {
            if (!controller.signal.aborted) {
                setResult({ id, doctor: null, error: true });
            }
        });
        return () => controller.abort();
    }, [id]);
    if (result.id !== id) {
        return <PageSkeleton label="Đang tải hồ sơ bác sĩ…" />;
    }
    const doctor = result.doctor;
    if (result.error || !doctor) {
        return (
            <div className="mx-auto max-w-xl p-5"><ClinicNotice tone="error">
                Không thể hiển thị hồ sơ bác sĩ này.
                <Link className="mt-2 block underline" to="/doctors">
                    Quay về danh sách bác sĩ
                </Link>
            </ClinicNotice></div>
        );
    }
    const years = experienceOf(doctor);
    const sections = [
        ['Giới thiệu bác sĩ', doctor.description],
        ['Quá trình đào tạo', doctor.education],
        ['Kinh nghiệm công tác', doctor.workExperience],
        ['Thế mạnh chuyên môn', doctor.expertise]
    ];
    return (
        <div className="dd-page">
            <DiscoveryHeader
                title={doctor.fullName}
                subtitle={doctor.specialtyName}
                parent={{ to: '/doctors', label: 'Bác sĩ' }}
            />
            <div className="dd-detail-layout">
                <div className="space-y-5">
                    <article className={`${panel} dd-profile-card`}>
                        <div className="flex flex-col gap-5 sm:flex-row">
                            <DoctorAvatar key={doctor.id} doctor={doctor} large />
                            <div className="flex-1">
                                <h2 className="text-xl font-bold text-slate-900">Thông tin chuyên môn</h2>
                                <p className="mt-3 text-slate-600">
                                    {doctor.degree || 'Bằng cấp chưa cập nhật'}
                                </p>
                                <div className="mt-5 rounded-xl bg-blue-50 p-4 text-blue-800">
                                    {years === null
                                        ? 'Kinh nghiệm chưa cập nhật'
                                        : `Khoảng ${years} năm hành nghề`}
                                </div>
                            </div>
                        </div>
                    </article>
                    {sections.filter(([, content]) => content).map(([title, content]) => (
                        <section key={title} className={`${panel} dd-profile-section`}>
                            <h3 className="text-xl font-bold text-slate-900">
                                {title}
                            </h3>
                            <p className="mt-3 whitespace-pre-wrap leading-relaxed text-slate-600">
                                {content}
                            </p>
                        </section>
                    ))}
                    {!sections.some(([, content]) => content) && <ClinicEmptyState title="Thông tin chuyên môn chi tiết đang được cập nhật." />}
                </div>
                <aside className={`${panel} dd-booking-panel h-fit lg:sticky lg:top-28`}>
                    <h3 className="text-xl font-bold">Đặt lịch khám</h3>
                    <p className="mt-3 text-sm leading-relaxed text-slate-500">
                        Chọn ngày và khung giờ phù hợp với lịch làm việc của bác sĩ.
                    </p>
                    <Link className={`${primary} mt-5 w-full`} to={bookingUrl(doctor)}>
                        Chọn lịch khám
                    </Link>
                    <Link className={`${secondary} mt-3 w-full`} to="/doctors">
                        Xem bác sĩ khác
                    </Link>
                </aside>
            </div>
        </div>
    );
}
export function SpecialtyList() {
    const [keyword, setKeyword] = useState('');
    const [reload, setReload] = useState(0);
    const [data, setData] = useState({
        loading: true,
        error: false,
        specialties: [],
        doctors: []
    });
    useEffect(() => {
        const controller = new AbortController();
        Promise.all([
            axiosClient.get('/specialties', {
                signal: controller.signal
            }),
            axiosClient.get('/doctors', {
                signal: controller.signal
            })
        ]).then(([specialties, doctors]) => {
            if (controller.signal.aborted) return;
            setData({
                loading: false,
                error: false,
                specialties: specialties.data.filter(s => s.active !== false),
                doctors: doctors.data.filter(d => d.active !== false)
            });
        }).catch(() => {
            if (!controller.signal.aborted) {
                setData({
                    loading: false,
                    error: true,
                    specialties: [],
                    doctors: []
                });
            }
        });
        return () => controller.abort();
    }, [reload]);
    const specialties = data.specialties.filter(s =>
        normalize(s.name).includes(normalize(keyword))
    );

    return (
        <div className="dd-page">
            <DiscoveryHeader
                title="Khám theo chuyên khoa"
                subtitle="Lựa chọn chuyên khoa phù hợp và tìm hiểu đội ngũ bác sĩ."
            />
            <div className="mx-auto max-w-7xl px-5 py-8 sm:px-8">
                <label className="mc-form-field max-w-lg mb-6">Tìm chuyên khoa<input
                    type="search"
                    value={keyword}
                    onChange={e => setKeyword(e.target.value)}
                    placeholder="Nhập tên chuyên khoa"
                /></label>
                {data.loading ? (
                    <PageSkeleton compact label="Đang tải chuyên khoa…" />
                ) : data.error ? (
                    <ClinicNotice tone="error">Không thể tải danh sách chuyên khoa. <button className="underline" type="button"
                        onClick={() => { setData(previous => ({ ...previous, loading: true, error: false })); setReload(value => value + 1); }}>Thử lại</button></ClinicNotice>
                ) : specialties.length === 0 ? (
                    <ClinicEmptyState title="Không tìm thấy chuyên khoa phù hợp.">Hãy thử một tên khác.</ClinicEmptyState>
                ) : (
                    <div className="dd-specialty-grid">
                        {specialties.map(s => (
                            <SpecialtyCard key={s.id} specialty={s} doctors={data.doctors} heading="h2" />
                        ))}
                    </div>
                )}
            </div>
        </div>
    );
}
