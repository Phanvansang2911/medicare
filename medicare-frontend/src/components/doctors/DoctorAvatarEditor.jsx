import { useEffect, useRef, useState } from 'react';
import axiosClient from '../../api/axiosClient';
import { resolveAvatarUrl } from '../../utils/doctorDiscovery';
const MAX_BYTES = 5 * 1024 * 1024;
const ALLOWED_TYPES = ['image/jpeg', 'image/png'];
export default function DoctorAvatarEditor({
    profile,
    onUpdated,
    disabled = false,
    onBusyChange
}) {
    const [selection, setSelection] = useState(null);
    const [busy, setBusy] = useState(false);
    const [message, setMessage] = useState('');
    const [messageType, setMessageType] = useState('info');
    const [failedUrl, setFailedUrl] = useState(null);
    const previewRef = useRef(null);
    const requestRef = useRef(false);
    useEffect(() => {
        return () => {
            if (previewRef.current) {
                URL.revokeObjectURL(previewRef.current);
            }
        };
    }, []);
    const avatarUrl =
        selection?.preview
        || resolveAvatarUrl(profile?.avatarUrl);
    const showImage =
        Boolean(avatarUrl)
        && failedUrl !== avatarUrl;
    const locked = busy || disabled;
    const notify = (text, type = 'info') => {
        setMessage(text);
        setMessageType(type);
    };
    const clearSelection = () => {
        if (previewRef.current) {
            URL.revokeObjectURL(previewRef.current);
            previewRef.current = null;
        }
        setSelection(null);
    };
    const selectFile = event => {
        const selected = event.target.files?.[0];
        event.target.value = '';
        if (!selected || locked) {
            return;
        }
        if (!ALLOWED_TYPES.includes(selected.type)) {
            notify('Chỉ hỗ trợ ảnh JPEG hoặc PNG.', 'error');
            return;
        }
        if (selected.size === 0) {
            notify('Tệp ảnh không có dữ liệu.', 'error');
            return;
        }
        if (selected.size > MAX_BYTES) {
            notify(
                'Dung lượng ảnh không được vượt quá 5 MB.',
                'error'
            );
            return;
        }
        clearSelection();
        const preview = URL.createObjectURL(selected);
        previewRef.current = preview;
        setSelection({
            file: selected,
            preview
        });
        setFailedUrl(null);
        setMessage('');
    };
    const beginRequest = () => {
        requestRef.current = true;
        setBusy(true);
        onBusyChange?.(true);
        setMessage('');
    };
    const endRequest = () => {
        requestRef.current = false;
        setBusy(false);
        onBusyChange?.(false);
    };
    const upload = async () => {
        if (!selection || locked || requestRef.current) {
            return;
        }
        beginRequest();
        try {
            const data = new FormData();
            data.append('file', selection.file);
            const response = await axiosClient.post(
                '/doctors/me/avatar',
                data,
                {
                    headers: {
                        'Content-Type': undefined
                    }
                }
            );
            onUpdated(response.data);
            clearSelection();
            setFailedUrl(null);
            notify(
                'Cập nhật ảnh đại diện thành công.',
                'success'
            );
        } catch (error) {
            notify(
                error.response?.data?.message
                || 'Không thể tải ảnh lên. Vui lòng thử lại.',
                'error'
            );
        } finally {
            endRequest();
        }
    };
    const remove = async () => {
        if (locked || requestRef.current || !profile?.avatarUrl) {
            return;
        }
        const confirmed = window.confirm(
            'Bạn có muốn xóa ảnh đại diện không?'
        );
        if (!confirmed) {
            return;
        }
        beginRequest();
        try {
            const response = await axiosClient.delete(
                '/doctors/me/avatar'
            );
            onUpdated(response.data);
            clearSelection();
            setFailedUrl(null);
            notify('Đã xóa ảnh đại diện.', 'success');
        } catch (error) {
            notify(
                error.response?.data?.message
                || 'Không thể xóa ảnh đại diện.',
                'error'
            );
        } finally {
            endRequest();
        }
    };
    const messageClass = messageType === 'error'
        ? 'text-red-600'
        : messageType === 'success'
            ? 'text-emerald-700'
            : 'text-slate-600';
    return (
        <div className="relative z-10 mt-6 mb-4 w-full space-y-3">
            <div className="mx-auto flex h-32 w-32 items-center justify-center overflow-hidden rounded-full border-4 border-white bg-blue-100 text-5xl font-bold text-blue-600 shadow-md">
                {showImage ? (
                    <img
                        src={avatarUrl}
                        alt="Ảnh đại diện bác sĩ"
                        className="h-full w-full object-cover"
                        onError={() => setFailedUrl(avatarUrl)}
                    />
                ) : (
                    profile?.fullName?.charAt(0)?.toUpperCase()
                    || 'U'
                )}
            </div>
            <label className={`inline-flex rounded-xl border border-blue-200 bg-blue-50 px-4 py-2 text-sm font-semibold text-blue-700 ${
                locked
                    ? 'cursor-not-allowed opacity-50'
                    : 'cursor-pointer hover:bg-blue-100'
            }`}>
                Chọn ảnh đại diện
                <input
                    type="file"
                    accept="image/jpeg,image/png"
                    disabled={locked}
                    className="sr-only"
                    onChange={selectFile}
                />
            </label>
            <p className="text-xs text-slate-500">
                JPEG hoặc PNG, tối đa 5 MB
            </p>
            {selection && (
                <div className="space-y-3">
                    <p className="break-all text-xs text-slate-500">
                        {selection.file.name}
                    </p>
                    <div className="flex justify-center gap-2">
                        <button
                            type="button"
                            disabled={locked}
                            onClick={upload}
                            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-semibold text-white disabled:opacity-50"
                        >
                            {busy ? 'Đang tải...' : 'Lưu ảnh'}
                        </button>
                        <button
                            type="button"
                            disabled={locked}
                            onClick={() => {
                                clearSelection();
                                setMessage('');
                            }}
                            className="rounded-lg bg-slate-100 px-4 py-2 text-sm font-semibold text-slate-700 disabled:opacity-50"
                        >
                            Hủy
                        </button>
                    </div>
                </div>
            )}
            {profile?.avatarUrl && !selection && (
                <button
                    type="button"
                    disabled={locked}
                    onClick={remove}
                    className="text-sm font-semibold text-red-600 hover:underline disabled:opacity-50"
                >
                    Xóa ảnh đại diện
                </button>
            )}
            {message && (
                <p
                    role={messageType === 'error' ? 'alert' : 'status'}
                    className={`text-sm ${messageClass}`}
                >
                    {message}
                </p>
            )}
        </div>
    );
}
