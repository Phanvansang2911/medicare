import { notifyIdentityChanged } from '../utils/profileIdentity';
import { toast } from '../utils/toast';
import AuthVisual from '../components/AuthVisual';
import GoogleSignIn from '../components/GoogleSignIn';
import { useState } from 'react';
import { useNavigate, Link, useSearchParams } from 'react-router-dom';
import { loginDestination } from '../utils/deposit';
import axiosClient from '../api/axiosClient';
import { ClinicNotice } from '../components/ClinicUI';

export default function Login() {
    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [error, setError] = useState('');
    const [loading, setLoading] = useState(false);
    const [showPassword, setShowPassword] = useState(false);
    const navigate = useNavigate();
    const [search] = useSearchParams();
    const returnTo = loginDestination(search.get('returnTo'));

    const handleGoogleLogin = async (idToken, proof) => {
        if (loading) return;
        setError('');
        setLoading(true);
        try {
            const response = await axiosClient.post(
                '/auth/google',
                { idToken, proof }
            );
            const data = response.data;
            if (!data.accessToken || data.user?.role !== 'PATIENT') {
                throw new Error('Invalid authentication response');
            }
            localStorage.setItem('token', data.accessToken);
            localStorage.setItem('user', JSON.stringify(data.user));
            notifyIdentityChanged();
            toast.auto(
                `Đăng nhập thành công! Chào ${data.user.fullName}`
            );
            navigate(data.user?.role === 'PATIENT' ? returnTo : '/', { replace: true });
        } catch (err) {
            const status = err.response?.status;
            const messages = {
                400: 'Thông tin đăng nhập Google không hợp lệ.',
                401: 'Phiên đăng nhập Google không hợp lệ hoặc đã hết hạn.',
                403: 'Tài khoản không được phép đăng nhập.',
                409: 'Tài khoản bị trùng hoặc chưa thể liên kết. Vui lòng kiểm tra lại phương thức đăng nhập.',
                503: 'Đăng nhập Google chưa được cấu hình.'
            };
            setError(
                messages[status] ||
                'Đăng nhập Google thất bại. Vui lòng thử lại.'
            );
        } finally {
            setLoading(false);
        }
    };
    const handleLogin = async (e) => {
        e.preventDefault();
        setError('');
        setLoading(true);

        try {
            const response = await axiosClient.post('/auth/login', { email, password });
            const data = response.data;

            // Lưu token và thông tin user vào localStorage
            localStorage.setItem('token', data.accessToken);
            localStorage.setItem('user', JSON.stringify(data.user));
            notifyIdentityChanged();

            toast.auto(`Đăng nhập thành công! Chào ${data.user.fullName}`);

            // Chuyển hướng dựa vào Role (tạm thời về trang chủ)
            if (data.user.role === 'ADMIN') {
                navigate('/admin'); // Sẽ làm sau
            } else if (data.user.role === 'DOCTOR') {
                navigate('/doctor');
            } else if (data.user.role === 'RECEPTIONIST') {
                navigate('/reception');
            } else {
                navigate(data.user?.role === 'PATIENT' ? returnTo : '/');
            }
        } catch (err) {
            setError(err.response?.data?.message || 'Đăng nhập thất bại. Vui lòng kiểm tra lại!');
        } finally {
            setLoading(false);
        }
    };

    return (
        <div className="mc-premium-page mc-auth-page">
    <div className="mc-auth-layout">
        <AuthVisual />
            <div className="mc-auth-form bg-white">
                <h1 className="mc-auth-title">Đăng nhập</h1>
                <p className="mc-auth-intro">Truy cập tài khoản MediCare của bạn.</p>

                {error && <ClinicNotice tone="error">{error}</ClinicNotice>}

                <form onSubmit={handleLogin} className="space-y-4">
                    <div>
                        <label htmlFor="login-email" className="block text-gray-700 text-sm font-medium mb-1">Email</label>
                        <input
                            id="login-email"
                            type="email"
                            autoComplete="username"
                            value={email}
                            onChange={(e) => setEmail(e.target.value)}
                            className="w-full border border-gray-300 rounded px-3 py-2 focus:outline-none focus:ring-2 focus:ring-blue-500"
                            required
                        />
                    </div>
                    <div>
                        <label htmlFor="login-password" className="block text-gray-700 text-sm font-medium mb-1">Mật khẩu</label>
                        <div className="mc-password-field">
                        <input
                            id="login-password"
                            type={showPassword ? 'text' : 'password'}
                            autoComplete="current-password"
                            value={password}
                            onChange={(e) => setPassword(e.target.value)}
                            className="w-full border border-gray-300 rounded px-3 py-2 focus:outline-none focus:ring-2 focus:ring-blue-500"
                            required
                        />
                        <button type="button" aria-label={showPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                            onClick={() => setShowPassword(value => !value)}>{showPassword ? 'Ẩn' : 'Hiện'}</button>
                        </div>
                    </div>
                    <div className="flex justify-end">
                        <Link
                            to="/forgot-password"
                            className="text-sm font-semibold text-blue-600 hover:underline"
                        >
                            Quên mật khẩu?
                        </Link>
                    </div>
                    <button
                        type="submit"
                        disabled={loading}
                        className="w-full bg-blue-600 text-white py-2 rounded hover:bg-blue-700 transition disabled:bg-blue-400"
                    >
                        {loading ? 'Đang xử lý...' : 'Đăng nhập'}
                    </button>
                </form>
                <GoogleSignIn
                    loading={loading}
                    onCredential={handleGoogleLogin}
                    onError={() => {
                        setError('Không thể đăng nhập Google. Vui lòng thử lại.');
                    }}
                />
                <p className="text-center text-sm text-gray-600 mt-4">
                    Chưa có tài khoản? <Link to="/register" className="text-blue-600 hover:underline">Đăng ký ngay</Link>
                </p>
            </div>
        </div>
    </div>
);
}
