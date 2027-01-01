import { syncProfileIdentity } from '../utils/profileIdentity';
import { toast } from '../utils/toast';
import { useState, useEffect, useMemo } from 'react';
import { Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import DoctorAvatarEditor from '../components/doctors/DoctorAvatarEditor';
import { ClinicNotice, PageSkeleton } from '../components/ClinicUI';
import { experienceOf } from '../utils/doctorDiscovery';

export default function Profile() {
    const userStr = localStorage.getItem('user');
    const identityToken = localStorage.getItem('token');
    const user = useMemo(() => {
        try { return JSON.parse(userStr || 'null'); }
        catch { return null; }
    }, [userStr]);
    const role = user?.role;
    const isClinical = role === 'PATIENT' || role === 'DOCTOR';
    const [profile, setProfile] = useState(() => isClinical ? null : user);
    const [isEditing, setIsEditing] = useState(false);
    const [saving, setSaving] = useState(false);
    const [avatarBusy, setAvatarBusy] = useState(false);
    const [formData, setFormData] = useState(() => isClinical ? {} : user || {});
    const [loading, setLoading] = useState(isClinical);
    const [error, setError] = useState('');
    const [formError, setFormError] = useState('');
    const [reload, setReload] = useState(0);

    useEffect(() => {
        if (role !== 'PATIENT' && role !== 'DOCTOR') return;
        const controller = new AbortController();
        const endpoint = role === 'PATIENT' ? '/patients/me' : '/doctors/me';
        axiosClient.get(endpoint, { signal: controller.signal })
            .then(({ data }) => {
                if (controller.signal.aborted) return;
                setProfile(data);
                syncProfileIdentity(data, identityToken);
                setFormData(data);
                setError('');
            })
            .catch(() => { if (!controller.signal.aborted) setError('Không thể tải hồ sơ cá nhân.'); })
            .finally(() => { if (!controller.signal.aborted) setLoading(false); });
        return () => controller.abort();
    }, [role, identityToken, reload]);

    const handleUpdate = async (e) => {
        e.preventDefault();
        if (saving || avatarBusy || !isClinical) {
            return;
        }
        if (!formData.fullName?.trim()) {
            setFormError('Vui lòng nhập họ và tên.');
            return;
        }
        setFormError('');
        setSaving(true);
        try {
            let res;
            if (role === 'PATIENT') {
                // Send only patient-editable fields; never send email or medicalNote.
                res = await axiosClient.put('/patients/me', {
                    fullName: formData.fullName?.trim() || '',
                    phone: formData.phone?.trim() || null,
                    dateOfBirth: formData.dateOfBirth || null,
                    gender: formData.gender || null,
                    address: formData.address?.trim() || null,
                });
            }
            else if (role === 'DOCTOR') {
                res = await axiosClient.put('/doctors/me', {
                    fullName: formData.fullName?.trim() || '',
                    phone: formData.phone?.trim() || null,
                    degree: formData.degree?.trim() || null,
                    description: formData.description?.trim() || null,
                    practiceStartYear: formData.practiceStartYear
                        ? Number(formData.practiceStartYear)
                        : null,
                    education: formData.education?.trim() || null,
                    workExperience: formData.workExperience?.trim() || null,
                    expertise: formData.expertise?.trim() || null
                });
            }

            setProfile(res.data);
            syncProfileIdentity(res.data, identityToken);
            setFormData(res.data);
            setIsEditing(false);
            toast.auto('Cập nhật hồ sơ thành công!');
        } catch (err) {
            setFormError(err.response?.data?.message || 'Không thể lưu hồ sơ cá nhân.');
        } finally {
            setSaving(false);
        }
    };

    const getRoleName = (r) => {
        if (r === 'DOCTOR') return 'Bác sĩ';
        if (r === 'PATIENT') return 'Bệnh nhân';
        if (r === 'RECEPTIONIST') return 'Lễ tân';
        return 'Quản trị viên';
    };

    if (loading) return <PageSkeleton label="Đang tải hồ sơ…" />;
    if (error) return <div className="mx-auto max-w-xl p-5"><ClinicNotice tone="error">{error} <button type="button" className="underline"
        onClick={() => { setLoading(true); setError(''); setReload(value => value + 1); }}>Thử lại</button></ClinicNotice></div>;
    if (!user) return <div className="mx-auto max-w-xl p-5"><ClinicNotice>Vui lòng <Link to="/login" className="underline">đăng nhập</Link> để xem hồ sơ.</ClinicNotice></div>;

    const years = role === 'DOCTOR' && profile ? experienceOf(profile) : null;
    const info = [
        ['Họ và tên', profile?.fullName], ['Email', profile?.email], ['Số điện thoại', profile?.phone],
        ...(role === 'PATIENT' ? [
            ['Ngày sinh', profile?.dateOfBirth?.split('-').reverse().join('/')],
            ['Giới tính', { MALE: 'Nam', FEMALE: 'Nữ', OTHER: 'Khác' }[profile?.gender]],
            ['Địa chỉ', profile?.address, true],
        ] : []),
        ...(role === 'DOCTOR' ? [
            ['Chuyên khoa', profile?.specialtyName], ['Học vị / Bằng cấp', profile?.degree],
            ['Năm bắt đầu hành nghề', profile?.practiceStartYear], ['Kinh nghiệm hành nghề', years == null ? null : `Khoảng ${years} năm`],
            ['Giới thiệu bản thân', profile?.description, true], ['Quá trình đào tạo', profile?.education, true],
            ['Kinh nghiệm công tác', profile?.workExperience, true], ['Thế mạnh chuyên môn', profile?.expertise, true],
        ] : []),
    ];
    const change = event => {
        const { name, value } = event.target;
        setFormData(previous => ({ ...previous, [name]: value }));
    };
    const canEdit = isClinical && !avatarBusy && !saving;
    return (
        <div className="mc-premium-page max-w-6xl mx-auto p-4 md:p-8">
            <header className="mc-premium-heading">
                <h1 className="text-3xl font-bold">Hồ sơ cá nhân</h1>
                <p className="text-slate-600 mt-2">Thông tin tài khoản và hồ sơ MediCare của bạn.</p>
            </header>

            <div className="mc-profile-layout">
                <section className="mc-panel mc-profile-identity" aria-label="Tài khoản MediCare">
                    {role === 'DOCTOR' ? (
                        <DoctorAvatarEditor profile={profile} disabled={saving} onBusyChange={setAvatarBusy}
                            onUpdated={updated => {
                                syncProfileIdentity(updated, identityToken);
                                setProfile(previous => ({ ...previous, avatarUrl: updated.avatarUrl }));
                                setFormData(previous => ({ ...previous, avatarUrl: updated.avatarUrl }));
                            }} />
                    ) : (
                        <div className="mc-profile-initial" aria-hidden="true">{profile?.fullName?.charAt(0).toUpperCase() || 'U'}</div>
                    )}
                    <h2 className="text-xl font-bold">{profile?.fullName}</h2>
                    <p className="mc-profile-role">{getRoleName(role)}</p>
                    <p className="text-sm text-slate-600 break-words">{profile?.email}</p>
                </section>

                <section className="mc-panel" aria-labelledby="profile-details-title">
                    <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
                        <h3 id="profile-details-title" className="text-xl font-bold">{isEditing ? 'Chỉnh sửa hồ sơ' : 'Chi tiết thông tin'}</h3>
                        {!isEditing && isClinical && <button type="button" className="mc-button mc-button--secondary"
                            disabled={!canEdit} onClick={() => { setFormData(profile); setFormError(''); setIsEditing(true); }}>Chỉnh sửa</button>}
                    </div>

                    {!isEditing ? (
                        <dl className="mc-details-grid">
                            {info.map(([label, value, wide]) => <div key={label} className={wide ? 'mc-detail-wide' : undefined}>
                                <dt>{label}</dt><dd>{value || 'Chưa cập nhật'}</dd>
                            </div>)}
                        </dl>
                    ) : (
                        <form onSubmit={handleUpdate} className="space-y-4">
                            {formError && <ClinicNotice tone="error">{formError}</ClinicNotice>}
                            <fieldset className="mc-details-grid" disabled={!canEdit}>
                                <label className="mc-form-field">Họ và tên
                                    <input name="fullName" autoComplete="name" maxLength={150} value={formData.fullName || ''} onChange={change} required />
                                </label>
                                <label className="mc-form-field">Số điện thoại
                                    <input name="phone" type="tel" autoComplete="tel" maxLength={20} value={formData.phone || ''} onChange={change} />
                                </label>
                                {role === 'PATIENT' && <>
                                    <label className="mc-form-field">Ngày sinh
                                        <input name="dateOfBirth" type="date" autoComplete="bday" value={formData.dateOfBirth || ''} onChange={change} />
                                    </label>
                                    <label className="mc-form-field">Giới tính
                                        <select name="gender" value={formData.gender || ''} onChange={change}>
                                            <option value="">Chưa chọn</option><option value="MALE">Nam</option>
                                            <option value="FEMALE">Nữ</option><option value="OTHER">Khác</option>
                                        </select>
                                    </label>
                                    <label className="mc-form-field mc-detail-wide">Địa chỉ
                                        <input name="address" autoComplete="street-address" value={formData.address || ''} onChange={change} />
                                    </label>
                                </>}
                                {role === 'DOCTOR' && <>
                                    <label className="mc-form-field">Học vị / Bằng cấp
                                        <input name="degree" maxLength={100} value={formData.degree || ''} onChange={change} />
                                    </label>
                                    <label className="mc-form-field">Năm bắt đầu hành nghề
                                        <input name="practiceStartYear" type="number" min={1900} max={new Date().getFullYear()}
                                            step={1} value={formData.practiceStartYear ?? ''} onChange={change} />
                                    </label>
                                    {[
                                        ['description', 'Giới thiệu bản thân'], ['education', 'Quá trình đào tạo'],
                                        ['workExperience', 'Kinh nghiệm công tác'], ['expertise', 'Thế mạnh chuyên môn'],
                                    ].map(([name, label]) => <label key={name} className="mc-form-field mc-detail-wide">{label}
                                        <textarea name={name} rows={3} maxLength={4000} value={formData[name] || ''} onChange={change} />
                                    </label>)}
                                </>}
                            </fieldset>
                            <div className="flex flex-wrap gap-3">
                                <button type="submit" className="mc-button" disabled={!canEdit}>{saving ? 'Đang lưu…' : 'Lưu thay đổi'}</button>
                                <button type="button" className="mc-button mc-button--secondary" disabled={saving}
                                    onClick={() => { setFormData(profile); setIsEditing(false); }}>Hủy bỏ</button>
                            </div>
                        </form>
                    )}
                </section>
            </div>
        </div>
    );
}
