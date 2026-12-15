import { useState } from 'react';
import { resolveAvatarUrl } from '../../utils/doctorDiscovery';
export default function AccountAvatar({ user }) {
    const [failedUrl, setFailedUrl] = useState(null);
    const url = user?.role === 'DOCTOR'
        ? resolveAvatarUrl(user.avatarUrl)
        : null;
    if (url && failedUrl !== url) {
        return (
            <img
                src={url}
                alt=""
                className="block h-full w-full rounded-lg object-cover"
                style={{
                    width: '100%',
                    height: '100%',
                    objectFit: 'cover'
                }}
                onError={() => setFailedUrl(url)}
            />
        );
    }
    return (
        user?.fullName?.trim()?.charAt(0)?.toUpperCase()
        || 'U'
    );
}
