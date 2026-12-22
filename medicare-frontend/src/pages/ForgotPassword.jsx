import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import AuthVisual from '../components/AuthVisual';
import axiosClient from '../api/axiosClient';
import { toast } from '../utils/toast';
import { notifyIdentityChanged } from '../utils/profileIdentity';
const STEPS = ['Email', 'Xác thực OTP', 'Mật khẩu mới'];
const INPUT_CLASS =
    'w-full border border-gray-300 rounded-lg px-4 py-3 ' +
    'focus:outline-none focus:ring-2 focus:ring-blue-500 ' +
    'disabled:bg-gray-100';
const BUTTON_CLASS =
    'w-full bg-blue-600 text-white py-3 rounded-lg ' +
    'font-semibold hover:bg-blue-700 transition ' +
    'disabled:bg-gray-400 disabled:cursor-not-allowed';
function getErrorMessage(error, fallback) {
    const status = error.response?.status;
    if (status === 429) {
        return 'Bạn đã gửi quá nhiều yêu cầu. Vui lòng thử lại sau.';
    }
    if (status >= 500) {
        return 'Hệ thống đang gặp sự cố. Vui lòng thử lại sau.';
    }
    if (!error.response) {
        return 'Không thể kết nối máy chủ. Vui lòng kiểm tra kết nối.';
    }
    return fallback;
}
function formatTime(seconds) {
    const minutes = Math.floor(seconds / 60);
    const remaining = seconds % 60;
    return `${String(minutes).padStart(2, '0')}:${String(remaining).padStart(2, '0')}`;
}
export default function ForgotPassword() {
    const navigate = useNavigate();
    const [step, setStep] = useState(1);
    const [email, setEmail] = useState('');
    const [otp, setOtp] = useState('');
    const [resetToken, setResetToken] = useState('');
    const [newPassword, setNewPassword] = useState('');
    const [confirmPassword, setConfirmPassword] = useState('');
    const [showPassword, setShowPassword] = useState(false);
    const [showConfirm, setShowConfirm] = useState(false);
    const [error, setError] = useState('');
    const [notice, setNotice] = useState('');
    const [loading, setLoading] = useState(false);
    const [resendAt, setResendAt] = useState(0);
    const [otpExpiresAt, setOtpExpiresAt] = useState(0);
    const [tokenExpiresAt, setTokenExpiresAt] = useState(0);
    const [now, setNow] = useState(() => Date.now());
    const busy = useRef(false);
    const resendSeconds = Math.max(
        0,
        Math.ceil((resendAt - now) / 1000)
    );
    const otpSeconds = Math.max(
        0,
        Math.ceil((otpExpiresAt - now) / 1000)
    );
    const tokenSeconds = Math.max(
        0,
        Math.ceil((tokenExpiresAt - now) / 1000)
    );
    useEffect(() => {
        if (step === 1) return undefined;
        const timer = window.setInterval(() => {
            setNow(Date.now());
        }, 1000);
        return () => window.clearInterval(timer);
    }, [step]);
    function beginRequest() {
        if (busy.current) return false;
        busy.current = true;
        setLoading(true);
        setError('');
        setNotice('');
        return true;
    }
    function endRequest() {
        busy.current = false;
        setLoading(false);
    }
    function startAgain() {
        if (busy.current) return;
        setStep(1);
        setOtp('');
        setResetToken('');
        setNewPassword('');
        setConfirmPassword('');
        setShowPassword(false);
        setShowConfirm(false);
        setResendAt(0);
        setOtpExpiresAt(0);
        setTokenExpiresAt(0);
        setError('');
        setNotice('');
    }
    async function requestOtp(event) {
        event?.preventDefault();
        if (step === 2 && resendSeconds > 0) return;
        const normalizedEmail = email.trim().toLowerCase();
        if (!normalizedEmail) {
            setError('Vui lòng nhập địa chỉ email.');
            return;
        }
        if (!beginRequest()) return;
        try {
            await axiosClient.post(
                '/auth/forgot-password',
                { email: normalizedEmail }
            );
            const issuedAt = Date.now();
            setEmail(normalizedEmail);
            setOtp('');
            setResetToken('');
            setNow(issuedAt);
            setResendAt(issuedAt + 60000);
            setOtpExpiresAt(issuedAt + 300000);
            setStep(2);
            setNotice(
                'Nếu tài khoản đủ điều kiện, mã xác thực sẽ được gửi đến email của bạn.'
            );
        } catch (err) {
            setError(getErrorMessage(
                err,
                'Không thể gửi mã xác thực. Vui lòng thử lại.'
            ));
        } finally {
            endRequest();
        }
    }
    async function verifyOtp(event) {
        event.preventDefault();
        if (!/^[0-9]{6}$/.test(otp)) {
            setError('Vui lòng nhập mã OTP gồm 6 chữ số.');
            return;
        }
        if (Date.now() >= otpExpiresAt) {
            setError('Mã OTP đã hết hạn. Vui lòng yêu cầu mã mới.');
            return;
        }
        if (!beginRequest()) return;
        try {
            const response = await axiosClient.post(
                '/auth/verify-otp',
                { email, otp }
            );
            const token = response.data?.resetToken;
            const expiresIn = Number(response.data?.expiresIn);
            if (
                typeof token !== 'string' ||
                !/^[A-Za-z0-9_-]{43}$/.test(token) ||
                !Number.isFinite(expiresIn) ||
                expiresIn <= 0
            ) {
                setError('Phản hồi xác thực không hợp lệ. Vui lòng yêu cầu mã mới.');
                return;
            }
            const verifiedAt = Date.now();
            setResetToken(token);
            setTokenExpiresAt(verifiedAt + expiresIn * 1000);
            setNow(verifiedAt);
            setOtp('');
            setStep(3);
            setNotice('Xác thực thành công. Hãy tạo mật khẩu mới.');
        } catch (err) {
            setError(getErrorMessage(
                err,
                'Mã OTP không hợp lệ, đã hết hạn hoặc vượt quá số lần thử.'
            ));
        } finally {
            endRequest();
        }
    }
    async function resetPassword(event) {
        event.preventDefault();
        if (!resetToken || Date.now() >= tokenExpiresAt) {
            setError('Phiên đặt lại mật khẩu đã hết hạn. Vui lòng bắt đầu lại.');
            return;
        }
        if (
            newPassword.length < 8 ||
            newPassword.length > 72 ||
            new TextEncoder().encode(newPassword).length > 72
        ) {
            setError('Mật khẩu phải có ít nhất 8 ký tự và không vượt quá 72 byte UTF-8.');
            return;
        }
        if (newPassword !== confirmPassword) {
            setError('Mật khẩu xác nhận không khớp.');
            return;
        }
        if (!beginRequest()) return;
        try {
            await axiosClient.post('/auth/reset-password', {
                email,
                resetToken,
                newPassword,
                confirmPassword
            });
            setResetToken('');
            setNewPassword('');
            setConfirmPassword('');
            localStorage.removeItem('token');
            localStorage.removeItem('user');
            notifyIdentityChanged();
            toast.auto(
                'Đổi mật khẩu thành công! Vui lòng đăng nhập lại.'
            );
            navigate('/login', { replace: true });
        } catch (err) {
            setError(getErrorMessage(
                err,
                'Không thể đặt lại mật khẩu. Phiên xác thực có thể đã hết hạn.'
            ));
        } finally {
            endRequest();
        }
    }
    return (
        <div className="mc-premium-page mc-auth-page">
            <div className="mc-auth-layout">
                <AuthVisual />
                <div className="mc-auth-form bg-white">
                    <h1 className="text-2xl font-bold text-center text-gray-800 mb-2">
                        {step === 1 && 'Quên mật khẩu'}
                        {step === 2 && 'Xác thực OTP'}
                        {step === 3 && 'Đặt lại mật khẩu'}
                    </h1>
                    <p className="text-sm text-center text-gray-500 mb-6">
                        Khôi phục quyền truy cập tài khoản MediCare
                    </p>
                    <ol
                        aria-label="Tiến trình khôi phục mật khẩu"
                        className="grid grid-cols-3 gap-2 mb-6"
                    >
                        {STEPS.map((label, index) => {
                            const number = index + 1;
                            const active = number === step;
                            const complete = number < step;
                            return (
                                <li
                                    key={label}
                                    aria-current={active ? 'step' : undefined}
                                    className="flex flex-col items-center gap-2 text-center"
                                >
                                    <span
                                        className={
                                            'w-9 h-9 rounded-full flex items-center justify-center text-sm font-bold ' +
                                            (active || complete
                                                ? 'bg-blue-600 text-white'
                                                : 'bg-gray-100 text-gray-500')
                                        }
                                    >
                                        {complete ? '✓' : number}
                                    </span>
                                    <span
                                        className={
                                            'text-xs ' +
                                            (active
                                                ? 'text-blue-600 font-semibold'
                                                : 'text-gray-500')
                                        }
                                    >
                                        {label}
                                    </span>
                                </li>
                            );
                        })}
                    </ol>
                    {error && (
                        <div
                            role="alert"
                            className="bg-red-50 border border-red-200 text-red-700 p-3 rounded-lg mb-4 text-sm"
                        >
                            {error}
                        </div>
                    )}
                    {notice && (
                        <div
                            role="status"
                            className="bg-blue-50 border border-blue-100 text-blue-700 p-3 rounded-lg mb-4 text-sm"
                        >
                            {notice}
                        </div>
                    )}
                    {step === 1 && (
                        <form onSubmit={requestOtp} className="space-y-4">
                            <div>
                                <label
                                    htmlFor="reset-email"
                                    className="block text-gray-700 text-sm font-semibold mb-2"
                                >
                                    Địa chỉ email
                                </label>
                                <input
                                    id="reset-email"
                                    type="email"
                                    autoComplete="email"
                                    value={email}
                                    onChange={(event) => setEmail(event.target.value)}
                                    placeholder="Nhập email của bạn"
                                    maxLength={255}
                                    disabled={loading}
                                    required
                                    className={INPUT_CLASS}
                                />
                            </div>
                            <button
                                type="submit"
                                disabled={loading}
                                className={BUTTON_CLASS}
                            >
                                {loading ? 'Đang gửi mã...' : 'Gửi mã xác thực'}
                            </button>
                        </form>
                    )}
                    {step === 2 && (
                        <form onSubmit={verifyOtp} className="space-y-4">
                            <div className="text-center">
                                <p className="text-sm text-gray-500">
                                    Email khôi phục
                                </p>
                                <p className="font-semibold text-gray-800 break-all">
                                    {email}
                                </p>
                                <button
                                    type="button"
                                    onClick={startAgain}
                                    disabled={loading}
                                    className="text-sm text-blue-600 hover:underline mt-1"
                                >
                                    Thay đổi email
                                </button>
                            </div>
                            <div>
                                <label
                                    htmlFor="reset-otp"
                                    className="block text-gray-700 text-sm font-semibold mb-2"
                                >
                                    Mã xác thực gồm 6 chữ số
                                </label>
                                <input
                                    id="reset-otp"
                                    type="text"
                                    inputMode="numeric"
                                    autoComplete="one-time-code"
                                    value={otp}
                                    onChange={(event) => {
                                        setOtp(
                                            event.target.value
                                                .replace(/[^0-9]/g, '')
                                                .slice(0, 6)
                                        );
                                    }}
                                    placeholder="000000"
                                    pattern="[0-9]{6}"
                                    maxLength={6}
                                    disabled={loading}
                                    required
                                    className={
                                        INPUT_CLASS +
                                        ' text-center text-2xl font-bold tracking-widest'
                                    }
                                />
                            </div>
                            <p className="text-sm text-center text-gray-500">
                                {otpSeconds > 0
                                    ? `Thời gian nhập mã: ${formatTime(otpSeconds)}`
                                    : 'Mã có thể đã hết hạn. Vui lòng yêu cầu mã mới.'}
                            </p>
                            <button
                                type="submit"
                                disabled={loading || otp.length !== 6 || otpSeconds === 0}
                                className={BUTTON_CLASS}
                            >
                                {loading ? 'Đang xác thực...' : 'Xác thực OTP'}
                            </button>
                            <div className="text-center text-sm text-gray-500">
                                Chưa nhận được mã?{' '}
                                <button
                                    type="button"
                                    onClick={requestOtp}
                                    disabled={loading || resendSeconds > 0}
                                    className="font-semibold text-blue-600 hover:underline disabled:text-gray-400 disabled:cursor-not-allowed"
                                >
                                    {resendSeconds > 0
                                        ? `Gửi lại sau ${resendSeconds}s`
                                        : 'Gửi lại mã'}
                                </button>
                            </div>
                        </form>
                    )}
                    {step === 3 && (
                        <form onSubmit={resetPassword} className="space-y-4">
                            <div>
                                <label
                                    htmlFor="new-password"
                                    className="block text-gray-700 text-sm font-semibold mb-2"
                                >
                                    Mật khẩu mới
                                </label>
                                <div className="relative">
                                    <input
                                        id="new-password"
                                        type={showPassword ? 'text' : 'password'}
                                        autoComplete="new-password"
                                        value={newPassword}
                                        onChange={(event) => setNewPassword(event.target.value)}
                                        minLength={8}
                                        maxLength={72}
                                        disabled={loading}
                                        required
                                        className={INPUT_CLASS + ' pr-16'}
                                    />
                                    <button
                                        type="button"
                                        aria-label="Hiện hoặc ẩn mật khẩu mới"
                                        aria-pressed={showPassword}
                                        onClick={() => setShowPassword(!showPassword)}
                                        className="absolute right-3 top-3 text-sm text-blue-600"
                                    >
                                        {showPassword ? 'Ẩn' : 'Hiện'}
                                    </button>
                                </div>
                                <p className="text-xs text-gray-500 mt-2">
                                    Tối thiểu 8 ký tự, tối đa 72 byte UTF-8.
                                </p>
                            </div>
                            <div>
                                <label
                                    htmlFor="confirm-password"
                                    className="block text-gray-700 text-sm font-semibold mb-2"
                                >
                                    Xác nhận mật khẩu mới
                                </label>
                                <div className="relative">
                                    <input
                                        id="confirm-password"
                                        type={showConfirm ? 'text' : 'password'}
                                        autoComplete="new-password"
                                        value={confirmPassword}
                                        onChange={(event) => setConfirmPassword(event.target.value)}
                                        maxLength={72}
                                        disabled={loading}
                                        required
                                        className={INPUT_CLASS + ' pr-16'}
                                    />
                                    <button
                                        type="button"
                                        aria-label="Hiện hoặc ẩn mật khẩu xác nhận"
                                        aria-pressed={showConfirm}
                                        onClick={() => setShowConfirm(!showConfirm)}
                                        className="absolute right-3 top-3 text-sm text-blue-600"
                                    >
                                        {showConfirm ? 'Ẩn' : 'Hiện'}
                                    </button>
                                </div>
                            </div>
                            <p className="text-sm text-center text-gray-500">
                                {tokenSeconds > 0
                                    ? `Phiên xác thực còn ${formatTime(tokenSeconds)}`
                                    : 'Phiên xác thực đã hết hạn.'}
                            </p>
                            <button
                                type="submit"
                                disabled={loading || tokenSeconds === 0}
                                className={BUTTON_CLASS}
                            >
                                {loading ? 'Đang đổi mật khẩu...' : 'Đặt lại mật khẩu'}
                            </button>
                            <button
                                type="button"
                                disabled={loading}
                                onClick={startAgain}
                                className="w-full text-sm text-blue-600 hover:underline"
                            >
                                Bắt đầu lại
                            </button>
                        </form>
                    )}
                    <div className="mt-6 text-center">
                        <Link
                            to="/login"
                            className="text-sm font-semibold text-blue-600 hover:underline"
                        >
                            ← Quay lại đăng nhập
                        </Link>
                    </div>
                </div>
            </div>
        </div>
    );
}