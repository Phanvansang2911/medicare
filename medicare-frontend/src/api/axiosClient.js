import axios from 'axios';

const axiosClient = axios.create({
    baseURL: import.meta.env.VITE_API_BASE_URL || (import.meta.env.DEV ? 'http://localhost:8080/api' : '/api'),
    headers: {
        'Content-Type': 'application/json',
    },
});

axiosClient.interceptors.request.use((config) => {
    if (
        config.url === '/auth/google' ||
        config.url === '/auth/google/nonce' ||
        config.url === '/auth/forgot-password' ||
        config.url === '/auth/verify-otp' ||
        config.url === '/auth/reset-password'
    ) {
        delete config.headers.Authorization;
        return config;
    }
    const token = localStorage.getItem('token');
    if (token) {
        config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
});

export default axiosClient;