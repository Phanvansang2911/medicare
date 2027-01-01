import { useEffect, useState } from 'react';
import { GoogleOAuthProvider, GoogleLogin } from '@react-oauth/google';
import axiosClient from '../api/axiosClient';
const clientId = import.meta.env.VITE_GOOGLE_CLIENT_ID?.trim();
export default function GoogleSignIn({
    onCredential,
    onError,
    loading
}) {
    const [challenge, setChallenge] = useState(null);
    const [failed, setFailed] = useState(false);
    const [attempt, setAttempt] = useState(0);
    useEffect(() => {
        if (!clientId) return;
        let active = true;
        let timer;
        const controller = new AbortController();
        axiosClient.post(
            '/auth/google/nonce',
            {},
            { signal: controller.signal, timeout: 12000 }
        ).then(({ data }) => {
            if (!active) return;
            if (!data.nonce || !data.proof) {
                throw new Error('Invalid Google challenge');
            }
            setChallenge(data);
            setFailed(false);
            timer = setTimeout(() => {
                if (active) {
                    setChallenge(null);
                    setFailed(true);
                }
            }, 290000);
        }).catch(() => {
            if (active) {
                setChallenge(null);
                setFailed(true);
            }
        });
        return () => {
            active = false;
            controller.abort();
            clearTimeout(timer);
        };
    }, [attempt]);
    const refreshChallenge = () => {
        setChallenge(null);
        setFailed(false);
        setAttempt(value => value + 1);
    };
    return (
        <div className="mc-google-sign-in">
            <div className="mc-auth-divider">hoặc</div>
            {!clientId ? (
                <p role="status" className="mc-google-unavailable">Đăng nhập Google chưa được cấu hình.</p>
            ) : failed ? (
                <button
                    type="button"
                    disabled={loading}
                    onClick={refreshChallenge}
                    className="mc-button mc-button--secondary w-full"
                >
                    Tải lại phiên đăng nhập Google
                </button>
            ) : challenge ? (
                <div
                    className={`flex justify-center ${
                        loading ? 'pointer-events-none opacity-60' : ''
                    }`}
                    aria-busy={loading}
                >
                    <GoogleOAuthProvider clientId={clientId} onScriptLoadError={() => {
                        setChallenge(null);
                        setFailed(true);
                    }}>
                        <GoogleLogin
                            key={challenge.nonce}
                            nonce={challenge.nonce}
                            onSuccess={(response) => {
                                const proof = challenge.proof;
                                setChallenge(null);
                                setFailed(true);
                                if (response.credential) {
                                    onCredential(
                                        response.credential,
                                        proof
                                    );
                                } else {
                                    onError();
                                }
                            }}
                            onError={() => {
                                setChallenge(null);
                                setFailed(true);
                                onError();
                            }}
                            theme="outline"
                            size="large"
                            text="continue_with"
                            shape="rectangular"
                            locale="vi"
                        />
                    </GoogleOAuthProvider>
                </div>
            ) : (
                <p role="status" className="text-center text-sm text-gray-500">
                    Đang chuẩn bị đăng nhập Google...
                </p>
            )}
            {clientId && <p className="mt-3 text-center text-xs text-gray-500">
                Dành cho tài khoản bệnh nhân.
            </p>}
        </div>
    );
}
