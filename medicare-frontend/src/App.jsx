import { BrowserRouter as Router, Routes, Route } from 'react-router-dom';
import Navbar from './components/Navbar';
import ClinicFooter from './components/ClinicFooter';
import Login from './pages/Login';
import Register from './pages/Register';
import Home from './pages/Home';
import PatientBooking from './pages/PatientBooking';
import Profile from './pages/Profile';
import DoctorDashboard from './pages/DoctorDashboard';
import PatientHistory from './pages/PatientHistory';
import DoctorSchedule from './pages/DoctorSchedule';
import AdminDashboard from './pages/AdminDashboard';
import ReceptionDashboard from './pages/ReceptionDashboard';
import DoctorQueueDashboard from './pages/DoctorQueueDashboard';
import RoleGate from './components/RoleGate';
import AiAssistant from './pages/AiAssistant';

function App() {
  return (
      <Router>
        <div className="min-h-screen bg-gray-50 font-sans flex flex-col">
          <Navbar />

          {/* Thay thế div container cũ bằng thẻ main */}
          <main className="flex-grow medicare-main">
            <Routes>
              <Route path="/" element={<Home />} />
              <Route path="/login" element={<Login />} />
              <Route path="/register" element={<Register />} />
              <Route path="/patient" element={<RoleGate role="PATIENT"><PatientBooking /></RoleGate>} />
              <Route path="/profile" element={<Profile />} />
              <Route path="/doctor" element={<RoleGate role="DOCTOR"><DoctorDashboard /></RoleGate>} />
              <Route path="/patient/history" element={<RoleGate role="PATIENT"><PatientHistory /></RoleGate>} />
              <Route path="/doctor/schedules" element={<RoleGate role="DOCTOR"><DoctorSchedule /></RoleGate>} />
              <Route path="/admin" element={<RoleGate role="ADMIN"><AdminDashboard /></RoleGate>} />
              <Route path="/reception" element={<RoleGate role="RECEPTIONIST"><ReceptionDashboard /></RoleGate>} />
              <Route path="/doctor/queue" element={<RoleGate role="DOCTOR"><DoctorQueueDashboard /></RoleGate>} />
              <Route path="/ai-assistant" element={<RoleGate role="PATIENT"><AiAssistant /></RoleGate>} />
            </Routes>
          </main>
          <ClinicFooter />
        </div>
      </Router>
  );
}

export default App;
