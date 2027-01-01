import { toast } from '../utils/toast';
import AuthVisual from '../components/AuthVisual';
import { useState } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import { ClinicNotice } from '../components/ClinicUI';

export default function Register() {
    const [formData, setFormData] = useState({
        email: '', password: '', fullName: '', phone: '',
        dateOfBirth: '', gender: 'MALE', address: ''
    });
    const [error, setError] = useState('');
    const [loading, setLoading] = useState(false);
    const navigate = useNavigate();

    const handleRegister = async (e) => {
        e.preventDefault();
        setError('');
        setLoading(true);

        try {
            await axiosClient.post('/auth/register', formData);
            toast.auto('Đăng ký thành công! Vui lòng đăng nhập.');
            navigate('/login');
        } catch (err) {
            setError(err.response?.data?.message || 'Đăng ký thất bại. Vui lòng thử lại!');
        } finally {
            setLoading(false);
        }
    };

    return (
        <div className="mc-premium-page mc-auth-page">
    <div className="mc-auth-layout">
        <AuthVisual />
            <div className="mc-auth-form bg-white">
                <h1 className="mc-auth-title">Tạo tài khoản mới</h1>
                <p className="mc-auth-intro">Đăng ký tài khoản bệnh nhân để đặt lịch khám.</p>

                {error && <ClinicNotice tone="error">{error}</ClinicNotice>}

                <form onSubmit={handleRegister} className="space-y-5">
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
                        <div>
                            <label htmlFor="register-name" className="block text-gray-700 text-sm font-semibold mb-1">Họ và tên <span className="text-red-500">*</span></label>
                            <input id="register-name" type="text" autoComplete="name" onChange={(e) => setFormData({...formData, fullName: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" required />
                        </div>
                        <div>
                            <label htmlFor="register-email" className="block text-gray-700 text-sm font-semibold mb-1">Email <span className="text-red-500">*</span></label>
                            <input id="register-email" type="email" autoComplete="email" onChange={(e) => setFormData({...formData, email: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" required />
                        </div>
                        <div>
                            <label htmlFor="register-password" className="block text-gray-700 text-sm font-semibold mb-1">Mật khẩu <span className="text-red-500">*</span></label>
                            <input id="register-password" type="password" autoComplete="new-password" aria-describedby="register-password-help" onChange={(e) => setFormData({...formData, password: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" required minLength={8} />
                            <small id="register-password-help" className="text-gray-500">Tối thiểu 8 ký tự.</small>
                        </div>
                        <div>
                            <label htmlFor="register-phone" className="block text-gray-700 text-sm font-semibold mb-1">Số điện thoại</label>
                            <input id="register-phone" type="tel" autoComplete="tel" onChange={(e) => setFormData({...formData, phone: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" />
                        </div>
                        <div>
                            <label htmlFor="register-dob" className="block text-gray-700 text-sm font-semibold mb-1">Ngày sinh</label>
                            <input id="register-dob" type="date" autoComplete="bday" onChange={(e) => setFormData({...formData, dateOfBirth: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" />
                        </div>
                        <div>
                            <label htmlFor="register-gender" className="block text-gray-700 text-sm font-semibold mb-1">Giới tính</label>
                            <select id="register-gender" onChange={(e) => setFormData({...formData, gender: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow">
                                <option value="MALE">Nam</option>
                                <option value="FEMALE">Nữ</option>
                                <option value="OTHER">Khác</option>
                            </select>
                        </div>
                        <div className="md:col-span-2">
                            <label htmlFor="register-address" className="block text-gray-700 text-sm font-semibold mb-1">Địa chỉ</label>
                            <input id="register-address" type="text" autoComplete="street-address" onChange={(e) => setFormData({...formData, address: e.target.value})} className="w-full border border-gray-300 rounded-lg px-4 py-2.5 focus:ring-2 focus:ring-blue-500 outline-none transition-shadow" />
                        </div>
                    </div>
                    <button type="submit" disabled={loading} className="w-full bg-blue-600 text-white py-3 rounded-lg font-bold hover:bg-blue-700 shadow-lg shadow-blue-200 transition-all disabled:bg-gray-400 mt-4">
                        {loading ? 'Đang xử lý...' : 'Đăng ký tài khoản'}
                    </button>
                </form>
                <p className="text-center text-sm text-gray-600 mt-6">
                    Đã có tài khoản? <Link to="/login" className="text-blue-600 font-semibold hover:underline">Đăng nhập</Link>
                </p>
            </div>
        </div>
    </div>
);
}
