import { useRef, useSyncExternalStore } from 'react';
import AccountAvatar from './doctors/AccountAvatar';
import {
    subscribeIdentity,
    identitySnapshot,
    notifyIdentityChanged
} from '../utils/profileIdentity';
import { useState } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';

function NavigationIcon({ name, size = 17 }) {
  const base = { width: size, height: size, viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', strokeWidth: 1.8, strokeLinecap: 'round', strokeLinejoin: 'round', 'aria-hidden': true };
  if (name === 'sparkles') return <svg {...base}><path d="m12 3 1.5 5.5L19 10l-5.5 1.5L12 17l-1.5-5.5L5 10l5.5-1.5z"/><path d="m19 17 .7 1.3L21 19l-1.3.7L19 21l-.7-1.3L17 19l1.3-.7z"/></svg>;
  if (name === 'home') return <svg {...base}><path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z" /></svg>;
  if (name === 'calendar') return <svg {...base}><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M7 3v4M17 3v4M3 10h18M8 15h3" /></svg>;
  if (name === 'history') return <svg {...base}><path d="M3 12a9 9 0 1 0 2.6-6.4L3 8" /><path d="M3 3v5h5M12 7v5l3 2" /></svg>;
  if (name === 'clock') return <svg {...base}><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></svg>;
  if (name === 'users') return <svg {...base}><circle cx="9" cy="8" r="3" /><path d="M3 20v-2a6 6 0 0 1 12 0v2M16 5a3 3 0 0 1 0 6M17 14a5 5 0 0 1 4 5v1" /></svg>;
  if (name === 'queue') return <svg {...base}><path d="M4 6h16M4 12h10M4 18h7" /><circle cx="18" cy="17" r="3" /><path d="m17 17 1 1 2-2" /></svg>;
  if (name === 'shield') return <svg {...base}><path d="m12 2 8 4v6c0 5-3.5 8.5-8 10-4.5-1.5-8-5-8-10V6z" /><path d="m9 12 2 2 4-4" /></svg>;
  if (name === 'user') return <svg {...base}><circle cx="12" cy="8" r="4" /><path d="M4 21a8 8 0 0 1 16 0" /></svg>;
  if (name === 'logout') return <svg {...base}><path d="M10 17l5-5-5-5M15 12H3" /><path d="M12 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-6" /></svg>;
  if (name === 'menu') return <svg {...base}><path d="M4 7h16M4 12h16M4 17h16" /></svg>;
  if (name === 'close') return <svg {...base}><path d="M5 5l14 14M19 5 5 19" /></svg>;
  return null;
}

const roleLabels = {
  PATIENT: 'Bệnh nhân',
  DOCTOR: 'Bác sĩ',
  RECEPTIONIST: 'Lễ tân',
  ADMIN: 'Quản trị',
};

export default function Navbar() {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [isMenuOpen, setMenuOpen] = useState(false);
  const menuButton = useRef(null);
  const nav = useRef(null);
  const userStr = useSyncExternalStore(subscribeIdentity, identitySnapshot);
  const user = (() => { try { return userStr ? JSON.parse(userStr) : null; } catch { return null; } })();
  const role = user?.role || 'GUEST';

  const workspace = Boolean(user) && !['/login', '/register', '/forgot-password'].includes(pathname);
  const links = [{ to: '/', label: user ? 'Tổng quan' : 'Trang chủ', icon: 'home' }];
  if (!user) {
    links.push({ to: '/doctors', label: 'Bác sĩ', icon: 'users' });
    links.push({ to: '/specialties', label: 'Chuyên khoa', icon: 'calendar' });
  }
  if (role === 'PATIENT') {
    links.push({ to: '/patient', label: 'Đặt lịch khám', icon: 'calendar' });
    links.push({ to: '/patient/history', label: 'Lịch sử khám', icon: 'history' });
    links.push({ to: '/ai-assistant', label: 'Trợ lý AI', icon: 'sparkles' });
  }
  if (role === 'DOCTOR') {
    links.push({ to: '/doctor/schedules', label: 'Ca làm việc', icon: 'clock' });
    links.push({ to: '/doctor', label: 'Lịch hẹn', icon: 'calendar' });
    links.push({ to: '/doctor/queue', label: 'Hàng đợi khám', icon: 'queue' });
  }
  if (role === 'RECEPTIONIST') {
    links.push({ to: '/reception', label: 'Quầy tiếp nhận', icon: 'users' });
  }
  if (role === 'ADMIN') {
    links.push({ to: '/admin', label: 'Quản trị hệ thống', icon: 'shield' });
  }

  const handleLogout = () => {
    localStorage.removeItem('token');
    localStorage.removeItem('user');
    notifyIdentityChanged();
    setMenuOpen(false);
    navigate('/login');
    window.location.reload();
  };

  const closeOnEscape = event => {
    if (event.key === 'Escape' && isMenuOpen) {
      setMenuOpen(false);
      menuButton.current?.focus();
    }
  };
  const toggleMenu = () => {
    if (isMenuOpen) setMenuOpen(false);
    else {
      setMenuOpen(true);
      requestAnimationFrame(() => nav.current?.querySelector('a')?.focus());
    }
  };

  return (
    <header className={`mc-header mc-role-${role.toLowerCase()}${workspace ? ' mc-header--workspace' : ''}`} onKeyDown={closeOnEscape}>
      <div className="mc-header__main">
        <div className="mc-header__inner">
          <Link to="/" className="mc-brand" onClick={() => setMenuOpen(false)} aria-label="MediCare - Trang chủ">
            <span className="mc-brand__mark" aria-hidden="true">
              <svg width="23" height="23" viewBox="0 0 24 24" fill="none"><path d="M12 4v16M4 12h16" stroke="white" strokeWidth="3.5" strokeLinecap="round" /></svg>
            </span>
            <span className="mc-brand__copy"><strong>Medi<span>Care</span></strong></span>
          </Link>

          <nav id="mc-nav-links" ref={nav} className={`mc-nav ${isMenuOpen ? ' mc-nav--open' : ''}`} aria-label="Điều hướng chính">
            {workspace && <span className="mc-nav-caption">{roleLabels[role]}</span>}
            {links.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={!['/doctors', '/specialties'].includes(item.to)}
                onClick={() => setMenuOpen(false)}
                className={({ isActive }) => `mc-nav__link ${isActive || (item.to === '/patient/history' &&
                  (pathname.startsWith('/patient/appointments/') || pathname === '/patient/payment/return')) ? 'mc-nav__link--active' : ''}`}
              >
                <NavigationIcon name={item.icon} />
                <span>{item.label}</span>
              </NavLink>
            ))}
          </nav>

          <div className="mc-header__actions">
            {user ? (
              <>
                <Link to="/profile" className="mc-account" aria-label="Hồ sơ cá nhân" onClick={() => setMenuOpen(false)}>
                  <span className="mc-account__avatar"><AccountAvatar user={user} /></span>
                  <span className="mc-account__copy"><strong>{user.fullName || 'Tài khoản MediCare'}</strong><small>{roleLabels[role] || role}</small></span>
                </Link>
                <button type="button" onClick={handleLogout} className="mc-logout" title="Đăng xuất">
                  <NavigationIcon name="logout" />
                  <span>Đăng xuất</span>
                </button>
              </>
            ) : (
              <div className="mc-guest-actions">
                <Link to="/login" className="mc-login-link">Đăng nhập</Link>
                <Link to="/register" className="mc-register-link">Tạo tài khoản</Link>
              </div>
            )}
            <button type="button" className="mc-menu-toggle" ref={menuButton} onClick={toggleMenu}
              aria-expanded={isMenuOpen} aria-controls="mc-nav-links" aria-label={isMenuOpen ? 'Đóng menu' : 'Mở menu'}>
              <NavigationIcon name={isMenuOpen ? 'close' : 'menu'} size={22} />
            </button>
          </div>
        </div>
      </div>
    </header>
  );
}
