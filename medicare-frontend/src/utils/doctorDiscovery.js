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
