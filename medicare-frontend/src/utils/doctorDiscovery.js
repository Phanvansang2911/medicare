import axiosClient from '../api/axiosClient';

export const normalize = value => String(value || '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .trim();

export function bookingUrl(doctor) {
    return `/patient?doctorId=${doctor.id}&specialtyId=${doctor.specialtyId}`;
}
export function experienceOf(doctor) {
    const year = doctor.practiceStartYear;
    const current = new Date().getFullYear();
    return Number.isInteger(year)
        && year >= 1900
        && year <= current
        ? current - year
        : null;
}

export function resolveAvatarUrl(value) {
    if (!value || typeof value !== 'string') {
        return null;
    }
    const prefix = '/api/doctors/avatars/';
    if (!value.startsWith(prefix)) {
        return null;
    }
    const fileName = value.slice(prefix.length);
    const pattern =
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.jpg$/;
    if (!pattern.test(fileName)) {
        return null;
    }
    return axiosClient.getUri({
        url: `/doctors/avatars/${fileName}`
    });
}
