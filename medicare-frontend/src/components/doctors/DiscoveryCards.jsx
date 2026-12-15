import { useState } from 'react';
import { resolveAvatarUrl } from '../../utils/doctorDiscovery';
import { Link } from 'react-router-dom';
import {
    normalize,
    bookingUrl,
    experienceOf
} from '../../utils/doctorDiscovery';
import '../../pages/DoctorDiscovery.css';
export function DiscoveryIcon({ name, className = '' }) {
    const paths = {
        calendar: 'M8 3v4M16 3v4M3 10h18M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Z',
        user: 'M20 21v-2a8 8 0 0 0-16 0v2M12 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8Z',
        briefcase: 'M9 6V4h6v2M4 7h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2ZM2 13h20M12 11v4',
        arrow: 'M5 12h14m-6-6 6 6-6 6',
        search: 'M21 21l-6-6M10 3a7 7 0 1 0 0 14 7 7 0 0 0 0-14Z',
        stethoscope: 'M5 3v7a5 5 0 0 0 10 0V3M3 3h4M13 3h4M10 15v2a5 5 0 0 0 10 0v-3M20 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4Z',
        baby: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM9 11h.01M15 11h.01M9 15q3 3 6 0M12 3q5 0 2 5',
        shield: 'M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11ZM12 8v8M8 12h8',
        ear: 'M6 9a6 6 0 1 1 12 0c0 5-5 6-5 10a3 3 0 0 1-6 0M9 9a3 3 0 0 1 6 0c0 2-3 3-3 5'
    };
    return (
        <svg
            className={`dd-icon ${className}`}
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.7"
            strokeLinecap="round"
            strokeLinejoin="round"
            aria-hidden="true"
        >
            <path d={paths[name] || paths.shield} />
        </svg>
    );
}
function specialtyVisual(name) {
    const q = normalize(name);
    if (q.includes('nhi khoa')) {
        return { theme: 'teal', icon: 'baby' };
    }
    if (q.includes('da lieu')) {
        return { theme: 'violet', icon: 'shield' };
    }
    if (q.includes('tai mui hong')) {
        return { theme: 'amber', icon: 'ear' };
    }
    return { theme: 'blue', icon: 'stethoscope' };
}
export function DoctorAvatar({ doctor, large = false }) {
    const [failedUrl, setFailedUrl] = useState(null);
    const url = resolveAvatarUrl(doctor.avatarUrl);
    const showImage = url && failedUrl !== url;
    return (
        <div className={`dd-portrait ${large ? 'dd-portrait-large' : ''}`}>
            {showImage ? (
                <img data-mc-doctor-portrait="true"
                    src={url}
                    alt={`Ảnh hồ sơ ${doctor.fullName}`}
                    loading={large ? 'eager' : 'lazy'}
                    onError={() => setFailedUrl(url)}
                />
            ) : (
                <div className="dd-portrait-placeholder">
                    <div className="dd-avatar-circle">
                        <DiscoveryIcon name="user" />
                    </div>
                    <span>Ảnh chưa cập nhật</span>
                </div>
            )}
        </div>
    );
}
export function DoctorCard({ doctor }) {
    const years = experienceOf(doctor);
    return (
        <article className="dd-doctor-card">
            <div className="dd-doctor-visual">
                <DoctorAvatar doctor={doctor} />
                <span className="dd-specialty-chip">
                    <DiscoveryIcon name="stethoscope" />
                    {doctor.specialtyName}
                </span>
            </div>
            <div className="dd-doctor-body">
                <Link
                    to={`/doctors/${doctor.id}`}
                    className="dd-doctor-name"
                >
                    {doctor.fullName}
                </Link>
                <p className="dd-degree">
                    {doctor.degree || 'Bằng cấp chưa cập nhật'}
                </p>
                <div className="dd-experience">
                    <span className="dd-experience-icon">
                        <DiscoveryIcon name="briefcase" />
                    </span>
                    <div>
                        <span>Kinh nghiệm hành nghề</span>
                        <strong>
                            {years === null
                                ? 'Chưa cập nhật'
                                : `Khoảng ${years} năm`}
                        </strong>
                    </div>
                </div>
                <p className="dd-doctor-description">
                    {doctor.description || 'Phòng khám MediCare'}
                </p>
                <div className="dd-card-actions">
                    <Link
                        to={`/doctors/${doctor.id}`}
                        className="dd-btn dd-btn-secondary"
                    >
                        Xem thông tin
                        <DiscoveryIcon name="arrow" />
                    </Link>
                    <Link
                        to={bookingUrl(doctor)}
                        className="dd-btn dd-btn-primary"
                    >
                        <DiscoveryIcon name="calendar" />
                        Đặt lịch khám
                    </Link>
                </div>
            </div>
        </article>
    );
}

export function SpecialtyCard({ specialty: s, doctors = [] }) {
    return (
        <Link

                                to={`/specialties/${s.id}`}
                                className={"dd-specialty-card"}
                            >
                                <div className={`dd-specialty-visual dd-theme-${specialtyVisual(s.name).theme}`}>
                                    <span className="dd-specialty-orbit" />
                                    <div className="dd-specialty-symbol">
                                        <DiscoveryIcon
                                            name={specialtyVisual(s.name).icon}
                                        />
                                    </div>
                                    <span className="dd-specialty-open">
                                        <DiscoveryIcon name="arrow" />
                                    </span>
                                </div>
                                <h2 className="dd-specialty-name">{s.name}</h2>
                                <p className="mt-3 flex-1 text-sm leading-relaxed text-slate-500">
                                    {s.description || 'Khám và chăm sóc sức khỏe.'}
                                </p>
                                <p className="mt-4 text-sm font-semibold text-slate-600">
                                    {doctors == null ? "..." : doctors.filter(
                                        d => String(d.specialtyId) === String(s.id)
                                    ).length} bác sĩ
                                </p>
                                <p className="mt-4 border-t border-slate-100 pt-4 text-sm font-bold text-blue-600">
                                    Khám phá chuyên khoa &rarr;
                                </p>
                            </Link>
    );
}
