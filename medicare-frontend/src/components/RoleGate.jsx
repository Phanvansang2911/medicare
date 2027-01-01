import { Navigate, useLocation } from 'react-router-dom';
import { loginDestination } from '../utils/deposit';

/** UI convenience only; authorization is enforced by Spring Security. */
export default function RoleGate({ role, children }) {
  const { pathname } = useLocation();
  const token = localStorage.getItem('token');
  let user;
  try {
    user = JSON.parse(localStorage.getItem('user') || 'null');
  } catch {
    user = null;
  }
  if (!token || !user) {
    const destination = loginDestination(pathname);
    return <Navigate to={destination === '/' ? '/login' : `/login?returnTo=${encodeURIComponent(destination)}`} replace />;
  }
  if (user.role !== role) return <Navigate to="/" replace />;
  return children;
}
