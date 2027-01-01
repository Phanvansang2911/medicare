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
        heartPulse: 'M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z M3 12h5l2-3 3 6 2-3h6',
        eye: 'M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Zm13 0a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z',
        bone: 'm8 9 8 6a2.6 2.6 0 1 1 3 3 2.6 2.6 0 1 1-4 2L7 14a2.6 2.6 0 1 1-3-3 2.6 2.6 0 1 1 4-2Z',
        tooth: 'M5 9c0-4 2-6 5-5l2 1 2-1c3-1 5 1 5 5 0 4-1 11-4 11-2 0-1-6-3-6s-1 6-3 6C6 20 5 13 5 9Z',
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
            data-icon={name}
        >
            <path d={paths[name] || paths.shield} />
        </svg>
    );
}
function specialtyVisual(name) {
    const q = normalize(name);
    if (q.includes('tim mach')) return { theme: 'rose', icon: 'heartPulse' };
    if (q.includes('nhi khoa')) {
        return { theme: 'teal', icon: 'baby' };
    }
    if (q.includes('da lieu')) {
        return { theme: 'violet', icon: 'shield' };
    }
    if (q.includes('tai mui hong')) {
        return { theme: 'amber', icon: 'ear' };
    }
    if (q.includes('mat')) return { theme: 'teal', icon: 'eye' };
    if (/xuong|chan thuong/.test(q)) return { theme: 'amber', icon: 'bone' };
    if (/rang|nha khoa/.test(q)) return { theme: 'blue', icon: 'tooth' };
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

export function SpecialtyCard({ specialty, doctors, heading: Heading = 'h3' }) {
    const { theme, icon } = specialtyVisual(specialty.name);
    const count = doctors?.filter(doctor => String(doctor.specialtyId) === String(specialty.id)).length;
    return (
        <Link to={`/specialties/${specialty.id}`} className="dd-specialty-card" aria-label={`Khám phá chuyên khoa ${specialty.name}`}>
            <div className={`dd-specialty-symbol dd-theme-${theme}`}><DiscoveryIcon name={icon} /></div>
            <Heading className="dd-specialty-name">{specialty.name}</Heading>
            <p className="dd-specialty-description">{specialty.description || 'Khám và chăm sóc sức khỏe.'}</p>
            <p className="dd-specialty-count">{count == null ? 'Chưa có số liệu bác sĩ' : `${count} bác sĩ`}</p>
            <span className="dd-specialty-cta">Khám phá chuyên khoa <DiscoveryIcon name="arrow" /></span>
        </Link>
    );
}
