import { Navigate } from 'react-router-dom';

/** UI convenience only; authorization is enforced by Spring Security. */
export default function RoleGate({ role, children }) {
  const token = localStorage.getItem('token');
  let user;
  try {
    user = JSON.parse(localStorage.getItem('user') || 'null');
  } catch {
    user = null;
  }
  if (!token || !user) return <Navigate to="/login" replace />;
  if (user.role !== role) return <Navigate to="/" replace />;
  return children;
}
