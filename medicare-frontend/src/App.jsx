import ToastHost from './components/ToastHost';
import './styles/medicare-premium.css';
import { lazy, Suspense } from 'react';
import { BrowserRouter as Router, Routes, Route } from 'react-router-dom';
import Navbar from './components/Navbar';
import ClinicFooter from './components/ClinicFooter';
import Login from './pages/Login';
import Register from './pages/Register';
import ForgotPassword from './pages/ForgotPassword';
import Home from './pages/Home';
import RoleGate from './components/RoleGate';
const PatientBooking = lazy(() => import('./pages/PatientBooking'));
const Profile = lazy(() => import('./pages/Profile'));
const DoctorDashboard = lazy(() => import('./pages/DoctorDashboard'));
const PatientHistory = lazy(() => import('./pages/PatientHistory'));
const DoctorSchedule = lazy(() => import('./pages/DoctorSchedule'));
const AdminDashboard = lazy(() => import('./pages/AdminDashboard'));
const ReceptionDashboard = lazy(() => import('./pages/ReceptionDashboard'));
const DoctorQueueDashboard = lazy(() => import('./pages/DoctorQueueDashboard'));
const AiAssistant = lazy(() => import('./pages/AiAssistant'));
const DoctorDirectory = lazy(() =>
    import('./pages/DoctorDiscovery').then(
        module => ({ default: module.DoctorDirectory })
    )
);
const DoctorDetail = lazy(() =>
    import('./pages/DoctorDiscovery').then(
        module => ({ default: module.DoctorDetail })
    )
);
const SpecialtyList = lazy(() =>
    import('./pages/DoctorDiscovery').then(
        module => ({ default: module.SpecialtyList })
    )
);
function App() {
  return (
    <Router>
      <div className="min-h-screen bg-gray-50 font-sans flex flex-col">
        <Navbar />
        <main className="flex-grow medicare-main">
          <Suspense
            fallback={
              <div
                role="status"
                className="py-12 text-center text-slate-500"
              >
                Đang tải trang...
              </div>
            }
          >
            <Routes>
              <Route path="/" element={<Home />} />
              <Route path="/login" element={<Login />} />
              <Route path="/register" element={<Register />} />
              <Route path="/forgot-password" element={<ForgotPassword />} />
              <Route path="/patient" element={
                <RoleGate role="PATIENT"><PatientBooking /></RoleGate>
              } />
              <Route path="/profile" element={<Profile />} />
              <Route path="/doctor" element={
                <RoleGate role="DOCTOR"><DoctorDashboard /></RoleGate>
              } />
              <Route path="/patient/history" element={
                <RoleGate role="PATIENT"><PatientHistory /></RoleGate>
              } />
              <Route path="/doctor/schedules" element={
                <RoleGate role="DOCTOR"><DoctorSchedule /></RoleGate>
              } />
              <Route path="/admin" element={
                <RoleGate role="ADMIN"><AdminDashboard /></RoleGate>
              } />
              <Route path="/reception" element={
                <RoleGate role="RECEPTIONIST"><ReceptionDashboard /></RoleGate>
              } />
              <Route path="/doctor/queue" element={
                <RoleGate role="DOCTOR"><DoctorQueueDashboard /></RoleGate>
              } />
              <Route path="/ai-assistant" element={
                <RoleGate role="PATIENT"><AiAssistant /></RoleGate>
              } />
            <Route path="/specialties" element={<SpecialtyList />} />
<Route path="/specialties/:id" element={<DoctorDirectory />} />
<Route path="/doctors" element={<DoctorDirectory />} />
<Route path="/doctors/:id" element={<DoctorDetail />} /></Routes>
          </Suspense>
        </main>
        <ClinicFooter />
      </div>
    <ToastHost />
        </Router>
  );
}
export default App;