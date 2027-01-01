import { useState } from 'react';
import { useChat } from '../../context';
import { GUEST_ROOM_KEY } from '../../utils/chatService';

// 열 때마다 새로 마운트되므로 room 값으로 초기화
const EditChatRoomModal = ({ room, onClose }) => {
    const { updateChatRoom } = useChat();
    const [form, setForm] = useState({
        name: room.name,
        description: room.description || '',
        capacity: String(room.capacity),
        isPrivate: room.isPrivate,
        password: '',
    });
    const [error, setError] = useState('');
    const [saving, setSaving] = useState(false);

    // 비로그인 사용자가 읽는 방이라 비공개로 바꿀 수 없음 (서버와 같은 조건)
    const canBePrivate = room.roomKey !== GUEST_ROOM_KEY;
    const needsPassword = form.isPrivate && !room.isPrivate;

    const change = (values) => {
        setForm((prev) => ({ ...prev, ...values }));
        setError('');
    };

    const handleSubmit = async (e) => {
        e.preventDefault();
        if (saving) return;

        const name = form.name.trim();
        if (!name) {
            setError('채팅방 이름을 입력해주세요.');
            return;
        }
        const capacity = Number(form.capacity);
        if (!Number.isInteger(capacity) || capacity < 2 || capacity > 500) {
            setError('최대 인원은 2~500명이어야 합니다.');
            return;
        }
        if (form.isPrivate && (needsPassword || form.password) && form.password.length !== 4) {
            setError('비밀번호는 4자리로 입력해주세요.');
            return;
        }

        setSaving(true);
        try {
            await updateChatRoom(room.id, { ...form, name, capacity });
            onClose();
        } catch (err) {
            setError(err.message);
            setSaving(false);
        }
    };

    return (
        <div className='modal-overlay' onClick={onClose}>
            <form
                className='modal-content'
                onClick={(e) => e.stopPropagation()}
                onSubmit={handleSubmit}
                noValidate
            >
                <h3>채팅방 수정</h3>
                <div className='form-group'>
                    <label htmlFor='edit-room-name'>채팅방 이름 *</label>
                    <input
                        id='edit-room-name'
                        type='text'
                        value={form.name}
                        onChange={(e) => change({ name: e.target.value })}
                        placeholder='채팅방 이름을 입력하세요'
                        maxLength={30}
                    />
                </div>
                <div className='form-group'>
                    <label htmlFor='edit-room-description'>설명</label>
                    <textarea
                        id='edit-room-description'
                        value={form.description}
                        onChange={(e) => change({ description: e.target.value })}
                        placeholder='채팅방 설명을 입력하세요'
                        maxLength={100}
                        rows={3}
                    />
                </div>
                <div className='form-group'>
                    <label htmlFor='edit-room-capacity'>최대 인원</label>
                    <input
                        id='edit-room-capacity'
                        type='number'
                        value={form.capacity}
                        onChange={(e) => change({ capacity: e.target.value })}
                        min={2}
                        max={500}
                    />
                </div>
                {canBePrivate && (
                    <div className='form-group'>
                        <label>
                            <input
                                type='checkbox'
                                checked={form.isPrivate}
                                onChange={(e) =>
                                    change({ isPrivate: e.target.checked, password: '' })
                                }
                            />
                            비공개 채팅방
                        </label>
                    </div>
                )}
                {form.isPrivate && (
                    <div className='form-group'>
                        <label htmlFor='edit-room-password'>
                            {needsPassword ? '비밀번호 (4자리) *' : '새 비밀번호 (4자리)'}
                        </label>
                        <input
                            id='edit-room-password'
                            type='password'
                            autoComplete='new-password'
                            value={form.password}
                            onChange={(e) => change({ password: e.target.value })}
                            placeholder={
                                needsPassword ? '비밀번호를 입력하세요' : '바꿀 때만 입력하세요'
                            }
                            maxLength={4}
                        />
                        <small>비밀번호를 바꾸면 다른 참여자는 새 비밀번호로 다시 입장해야 합니다.</small>
                    </div>
                )}
                {error && (
                    <p className='form-error' role='alert'>
                        {error}
                    </p>
                )}
                <div className='modal-buttons'>
                    <button type='submit' className='create-btn' disabled={saving}>
                        {saving ? '저장 중...' : '저장'}
                    </button>
                    <button type='button' onClick={onClose} className='cancel-btn'>
                        취소
                    </button>
                </div>
            </form>
        </div>
    );
};

export default EditChatRoomModal;
