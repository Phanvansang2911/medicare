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
            { signal: controller.signal }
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
    if (!clientId) return null;
    return (
        <div className="mt-5">
            <div className="flex items-center gap-3 mb-4">
                <div className="flex-1 border-t border-gray-200" />
                <span className="text-sm text-gray-500">Hoặc</span>
                <div className="flex-1 border-t border-gray-200" />
            </div>
            {failed ? (
                <button
                    type="button"
                    disabled={loading}
                    onClick={refreshChallenge}
                    className="w-full border rounded-lg px-4 py-2 text-sm text-blue-600"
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
                    <GoogleOAuthProvider clientId={clientId}>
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
                            text="signin_with"
                            shape="rectangular"
                            locale="vi"
                        />
                    </GoogleOAuthProvider>
                </div>
            ) : (
                <p className="text-center text-sm text-gray-500">
                    Đang chuẩn bị đăng nhập Google...
                </p>
            )}
            <p className="mt-3 text-center text-xs text-gray-500">
                Dành cho tài khoản bệnh nhân.
            </p>
        </div>
    );
}