import clinicPhoto from '../assets/medicare-consultation.jpg';

export default function AuthVisual() {
    return (
        <aside className="mc-auth-visual">
            <div className="mc-auth-mark">
                <svg
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="1.7"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                >
                    <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z" />
                    <path d="M3 12h5l2-4 4 8 2-4h5" />
                </svg>
            </div>
            <img src={clinicPhoto} alt="" width="1536" height="1024" />
            <div className="mc-auth-visual-copy">
                <h2>Lịch khám trong tầm tay</h2>
                <p>Đặt lịch và theo dõi lịch hẹn với MediCare.</p>
            </div>
        </aside>
    );
}
