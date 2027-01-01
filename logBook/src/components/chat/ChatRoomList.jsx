import { Swiper, SwiperSlide } from 'swiper/react';
import { EffectCoverflow, Navigation } from 'swiper/modules';
import { useChat, useAuth } from '../../context';
import { GUEST_ROOM_KEY } from '../../utils/chatService';
import { useCallback, useMemo } from 'react';
import 'swiper/css/effect-coverflow';
import 'swiper/css/navigation';
import 'swiper/css';

const ChatRoomList = ({ onCreateRoom, onEditRoom, onPasswordModal }) => {
    const { chatRoomList, currentChatRoom, switchChatRoom, deleteChatRoom, roomUsers } = useChat();
    const { currentUser, isLogin, effectiveRole } = useAuth();

    // 특정 채팅방의 실제 접속 유저수 가져오기 - 메모이제이션
    const getRoomUserCount = useCallback(
        (roomKey) => {
            const users = roomUsers[roomKey] || [];
            return users.length;
        },
        [roomUsers]
    );

    // 표시할 채팅방 목록 메모이제이션
    const displayRooms = useMemo(() => {
        return isLogin
            ? chatRoomList
            : chatRoomList.filter((room) => room.roomKey === GUEST_ROOM_KEY);
    }, [isLogin, chatRoomList]);

    // 채팅방 클릭 핸들러 - 메모이제이션
    const handleRoomClick = useCallback(
        (room) => {
            if (room.isPrivate) {
                onPasswordModal(room);
            } else {
                switchChatRoom(room);
            }
        },
        [switchChatRoom, onPasswordModal]
    );

    // 기본 방은 관리자만, 나머지는 만든 사람만 수정 가능 (서버와 같은 조건)
    const canEditRoom = (room) =>
        isLogin &&
        (room.isSystem ? effectiveRole === 'ADMIN' : room.loginId === currentUser?.loginId);

    // 채팅방 삭제 핸들러 - 메모이제이션
    const handleDeleteRoom = useCallback(
        async (room, e) => {
            e.stopPropagation();

            if (room.isSystem) {
                alert('기본 채팅방은 삭제할 수 없습니다.');
                return;
            }

            if (!isLogin || room.loginId !== currentUser?.loginId) {
                alert('본인이 생성한 채팅방만 삭제할 수 있습니다.');
                return;
            }

            if (
                confirm(
                    `"${room.name}" 채팅방을 삭제하시겠습니까?\n\n⚠️ 주의: 채팅방과 함께 모든 채팅 내역이 영구적으로 삭제됩니다.`
                )
            ) {
                try {
                    await deleteChatRoom(room.id);
                } catch (error) {
                    alert(error.message || '채팅방 삭제에 실패했습니다.');
                    console.error('채팅방 삭제 오류:', error);
                }
            }
        },
        [isLogin, currentUser, deleteChatRoom]
    );

    return (
        <div id='ChatRoomList'>
            <div className='chat-room-list-header'>
                <h3>채팅방 목록</h3>
                {currentChatRoom && (
                    <div className='current-room'>
                        현재: <strong>{currentChatRoom.name}</strong>
                    </div>
                )}
                {isLogin && (
                    <button className='create-room-btn' onClick={onCreateRoom}>
                        채팅방 생성
                    </button>
                )}
            </div>

            {!isLogin && (
                <div className='login-notice'>
                    <p>로그인하시면 더 많은 채팅방을 이용할 수 있습니다.</p>
                </div>
            )}

            <Swiper
                effect={'coverflow'}
                grabCursor={false}
                centeredSlides={true}
                slidesPerView={'auto'}
                allowTouchMove={true}
                touchStartPreventDefault={false}
                navigation={true}
                coverflowEffect={{
                    rotate: 50,
                    stretch: 0,
                    depth: 100,
                    modifier: 1,
                    slideShadows: true,
                }}
                modules={[EffectCoverflow, Navigation]}
                className='chat-room-swiper'
            >
                {displayRooms.map((room) => (
                    <SwiperSlide key={room.id}>
                        <div
                            className={`chat-room-card ${
                                currentChatRoom?.id === room.id ? 'active' : ''
                            } ${room.isSystem ? 'system-room' : 'user-room'}`}
                            onClick={(e) => {
                                // 수정·삭제 버튼이나 시스템 배지 클릭이 아닌 경우에만 채팅방 클릭 처리
                                if (
                                    !e.target.closest('.delete-room-btn') &&
                                    !e.target.closest('.edit-room-btn') &&
                                    !e.target.closest('.system-badge')
                                ) {
                                    handleRoomClick(room);
                                }
                            }}
                        >
                            <div className='room-name'>{room.name}</div>
                            <div className='room-info'>
                                <span className='room-users'>
                                    {/* 접속자는 현재 들어가 있는 방만 구독하므로 나머지는 정원만 표시 */}
                                    {currentChatRoom?.id === room.id
                                        ? `${getRoomUserCount(room.roomKey)}/${room.capacity}`
                                        : `정원 ${room.capacity}`}
                                </span>
                                {room.isPrivate && (
                                    <span className='room-private' title='비공개 채팅방'>
                                        🔒
                                    </span>
                                )}
                            </div>
                            <div className='room-description'>{room.description}</div>
                            <div className='room-admin'>관리자: {room.admin}</div>

                            {canEditRoom(room) && (
                                <button
                                    className='edit-room-btn'
                                    onClick={() => onEditRoom(room)}
                                    title='채팅방 수정'
                                    aria-label={`${room.name} 수정`}
                                >
                                    ✏️
                                </button>
                            )}

                            {/* 🔑 시스템 채팅방이 아닌 경우에만 삭제 버튼 표시 */}
                            {isLogin && !room.isSystem && room.loginId === currentUser?.loginId && (
                                <button
                                    className='delete-room-btn'
                                    onClick={(e) => handleDeleteRoom(room, e)}
                                    title='채팅방 삭제'
                                >
                                    🗑️
                                </button>
                            )}

                            {/* 시스템 채팅방 표시 */}
                            {room.isSystem && (
                                <div className='system-badge' title='기본 채팅방'>
                                    🏛️ 기본방
                                </div>
                            )}
                        </div>
                    </SwiperSlide>
                ))}
            </Swiper>

            {displayRooms.length === 0 && <div className='no-rooms'>채팅방이 없습니다.</div>}
        </div>
    );
};

export default ChatRoomList;
