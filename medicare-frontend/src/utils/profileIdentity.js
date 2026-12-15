export const IDENTITY_EVENT = 'medicare:identity-changed';
export function readIdentity() {
    try {
        return JSON.parse(
            localStorage.getItem('user') || 'null'
        );
    } catch {
        return null;
    }
}
export function notifyIdentityChanged() {
    window.dispatchEvent(new Event(IDENTITY_EVENT));
}
export function subscribeIdentity(callback) {
    window.addEventListener(IDENTITY_EVENT, callback);
    window.addEventListener('storage', callback);
    return () => {
        window.removeEventListener(IDENTITY_EVENT, callback);
        window.removeEventListener('storage', callback);
    };
}
export function identitySnapshot() {
    return localStorage.getItem('user');
}
export function syncProfileIdentity(profile, expectedToken) {
    const token = localStorage.getItem('token');
    if (
        !token
        || token !== expectedToken
        || !profile
    ) {
        return;
    }
    const current = readIdentity();
    if (!current) return;
    const updated = { ...current };
    if (typeof profile.fullName === 'string') {
        updated.fullName = profile.fullName;
    }
    if (
        current.role === 'DOCTOR'
        && 'avatarUrl' in profile
    ) {
        updated.avatarUrl = profile.avatarUrl || null;
    }
    const serialized = JSON.stringify(updated);
    if (serialized === localStorage.getItem('user')) {
        return;
    }
    localStorage.setItem('user', serialized);
    notifyIdentityChanged();
}
