import {
    collection,
    addDoc,
    onSnapshot,
    orderBy,
    query,
    serverTimestamp,
    limit,
    limitToLast,
    deleteDoc,
    doc,
    where,
    getDocs,
    setDoc,
    updateDoc,
    getDoc,
} from 'firebase/firestore';
import { db } from '../firebase/config';
import apiClient from './apiClient';
import { ensureFirebaseUser, isFirebaseSignedIn } from './firebaseAuth';

// 비로그인 사용자가 읽을 수 있는 방의 키 (서버, firestore.rules와 동일). 방 이름이 바뀌어도 그대로다.
export const GUEST_ROOM_KEY = '일반 채팅방';

/**
 * 채팅방 키를 sanitize하여 collection 이름으로 사용 가능하게 변환.
 * 예전 방은 만들 때의 이름이 키이므로 특수문자와 공백이 들어 있을 수 있다.
 * @param {string} roomKey - 채팅방 고정 키 (room.roomKey)
 * @returns {string} - sanitize된 collection 이름
 */
export const sanitizeRoomKey = (roomKey) => {
    // 특수문자 제거하고 공백을 언더스코어로 변경
    return roomKey
        .replace(/[^a-zA-Z0-9가-힣\s]/g, '') // 특수문자 제거
        .replace(/\s+/g, '_') // 공백을 언더스코어로 변경
        .toLowerCase(); // 소문자로 변환
};

/**
 * 채팅방의 메시지 collection 이름 생성
 * @param {string} roomKey - 채팅방 고정 키
 * @returns {string} - Firebase collection 이름
 */
export const getChatRoomCollectionName = (roomKey) => {
    const sanitized = sanitizeRoomKey(roomKey);
    return `chatroom_${sanitized}_messages`;
};

/**
 * 특정 채팅방에 메시지 전송
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string} messageText - 메시지 내용
 * @param {string|number} userId - 사용자 ID (백엔드 id, DB PK)
 * @param {string} nickName - 사용자 닉네임 (백엔드 nickName과 동일)
 * @param {string} sessionId - 세션 ID (비로그인 사용자용, 선택사항)
 * @param {string} loginId - 로그인 ID (백엔드 loginId, 프로필 조회용)
 * @returns {Promise<string>} - 생성된 메시지 ID
 */
export const sendMessageToRoom = async (
    roomKey,
    messageText,
    userId,
    nickName,
    sessionId = null,
    loginId = null
) => {
    try {
        const collectionName = getChatRoomCollectionName(roomKey);
        // 작성자 정보는 서버가 발급한 값을 우선 사용 (Firestore 규칙이 같은 값인지 검사)
        const identity = await ensureFirebaseUser(userId);
        const authorLoginId = identity?.loginId ?? loginId;

        const messageData = {
            text: messageText,
            userId: identity?.userId ?? userId,
            nickName: identity?.nickName ?? nickName,
            roomName: roomKey, // 규칙이 정한 필드 이름이라 유지
            sessionId: sessionId,
            timestamp: serverTimestamp(),
            ...(authorLoginId != null && authorLoginId !== '' && { loginId: authorLoginId }),
        };

        const docRef = await addDoc(collection(db, collectionName), messageData);
        return docRef.id;
    } catch (error) {
        console.error('메시지 전송 오류:', error);
        throw error;
    }
};

/**
 * 특정 채팅방의 메시지들을 실시간으로 구독
 * @param {string} roomKey - 채팅방 고정 키
 * @param {function} onMessagesUpdate - 메시지 업데이트 콜백 함수
 * @param {function} onError - 에러 처리 콜백 함수
 * @param {number} messageLimit - 가져올 최근 메시지 개수 (기본값: 100)
 * @returns {function} - 구독 해제 함수
 */
export const subscribeToRoomMessages = (
    roomKey,
    onMessagesUpdate,
    onError,
    messageLimit = 100
) => {
    try {
        const collectionName = getChatRoomCollectionName(roomKey);

        const messagesQuery = query(
            collection(db, collectionName),
            orderBy('timestamp', 'asc'),
            limitToLast(messageLimit)
        );

        const unsubscribe = onSnapshot(
            messagesQuery,
            (snapshot) => {
                const messageList = [];
                snapshot.forEach((doc) => {
                    messageList.push({
                        id: doc.id,
                        ...doc.data(),
                    });
                });
                onMessagesUpdate(messageList);
            },
            (error) => {
                console.error(`채팅방 ${roomKey} 메시지 구독 오류:`, error);

                // 특정 오류 유형에 따른 처리
                if (error.code === 'permission-denied') {
                    // 빈 메시지 배열로 초기화
                    onMessagesUpdate([]);
                } else if (error.code === 'unavailable') {
                    console.warn(`Firebase 서비스 일시적 불가. 재시도합니다.`);
                } else {
                    console.error(`알 수 없는 오류:`, error.code, error.message);
                }

                if (onError) onError(error);
            }
        );

        return unsubscribe;
    } catch (error) {
        console.error('메시지 구독 설정 오류:', error);
        if (onError) onError(error);
        return null;
    }
};

/**
 * 특정 채팅방에서 메시지 삭제
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string} messageId - 삭제할 메시지 ID
 * @returns {Promise<void>}
 */
export const deleteMessageFromRoom = async (roomKey, messageId) => {
    try {
        const collectionName = getChatRoomCollectionName(roomKey);
        await deleteDoc(doc(db, collectionName, messageId));
    } catch (error) {
        console.error('메시지 삭제 오류:', error);
        throw error;
    }
};

/**
 * 채팅방 목록 조회 (MySQL API). 채팅방 관리는 백엔드, 메시지는 Firebase.
 * @returns {Promise<Array>} - 채팅방 목록
 */
export const fetchChatRoomList = async () => {
    const { data } = await apiClient.get('/chat/chat-rooms');
    return data.chatRooms || [];
};

/**
 * 채팅방 생성 (MySQL API). 인증 필요.
 * @param {Object} roomData - { name, description?, capacity?, isPrivate?, password? }
 * @returns {Promise<Object>} - 생성된 채팅방 (id, name, admin, userId, ...)
 */
export const createChatRoomViaApi = async (roomData) => {
    const { data } = await apiClient.post('/chat/chat-rooms', {
        name: roomData.name?.trim() || '',
        description: roomData.description || '',
        capacity: roomData.capacity ?? 50,
        isPrivate: roomData.isPrivate || false,
        password: roomData.isPrivate ? roomData.password || '' : undefined,
    });
    return data;
};

/**
 * 채팅방 수정 (MySQL API). 일반 방은 생성자, 기본 방은 관리자만 가능.
 * @param {number} roomId - 수정할 채팅방 ID
 * @param {Object} roomData - { name, description, capacity, isPrivate, password }. password가 비어 있으면 기존 비밀번호 유지
 * @returns {Promise<Object>} - 수정된 채팅방
 */
export const updateChatRoomViaApi = async (roomId, roomData) => {
    const { data } = await apiClient.patch(`/chat/chat-rooms/${roomId}`, {
        name: roomData.name,
        description: roomData.description,
        capacity: roomData.capacity,
        isPrivate: roomData.isPrivate,
        password: roomData.isPrivate && roomData.password ? roomData.password : undefined,
    });
    return data;
};

/**
 * 채팅방 삭제 (MySQL API). 생성자만 가능.
 * @param {number} roomId - 삭제할 채팅방 ID
 */
export const deleteChatRoomViaApi = async (roomId) => {
    await apiClient.delete(`/chat/chat-rooms/${roomId}`);
};

/**
 * 비공개방 비밀번호 검증 (MySQL API).
 * @param {number} roomId - 채팅방 ID
 * @param {string} password - 입력 비밀번호
 * @returns {Promise<boolean>} - 일치 여부
 */
export const validateRoomPasswordViaApi = async (roomId, password) => {
    const { data } = await apiClient.post(`/chat/chat-rooms/${roomId}/validate-password`, {
        password: password || '',
    });
    return data.valid === true;
};

/**
 * 특정 채팅방의 메시지 개수 확인 (컬렉션 존재 여부 확인용)
 * @param {string} roomKey - 채팅방 고정 키
 * @returns {Promise<number>} - 메시지 개수
 */
export const getRoomMessageCount = async (roomKey) => {
    try {
        const collectionName = getChatRoomCollectionName(roomKey);
        const messagesQuery = query(collection(db, collectionName), limit(1));
        const snapshot = await getDocs(messagesQuery);
        return snapshot.size;
    } catch (error) {
        console.error(`채팅방 ${roomKey} 메시지 개수 확인 오류:`, error);
        return 0;
    }
};

/**
 * 채팅방에 첫 번째 메시지가 전송될 때 collection을 초기화
 * @param {string} roomKey - 채팅방 고정 키
 * @returns {Promise<void>}
 */
export const initializeChatRoom = async (roomKey) => {
    try {
        const messageCount = await getRoomMessageCount(roomKey);
        if (messageCount === 0) {
            // 채팅방 초기화 준비 완료
        }
    } catch (error) {
        console.error(`채팅방 ${roomKey} 초기화 오류:`, error);
        throw error;
    }
};

/**
 * 채팅방별 접속 유저 관리를 위한 함수들
 */

/**
 * 채팅방에 사용자 접속 등록 (더 강력한 presence 시스템)
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string|number} userId - 사용자 ID (백엔드 id, DB PK)
 * @param {string} nickName - 사용자 닉네임 (백엔드 nickName과 동일)
 * @param {string} sessionId - 세션 ID (비로그인 사용자용, 선택사항)
 * @param {string} loginId - 로그인 ID (백엔드 loginId, 프로필 조회용)
 * @returns {Promise<void>}
 */
export const joinChatRoom = async (
    roomKey,
    userId,
    nickName,
    sessionId = null,
    loginId = null
) => {
    try {
        const identity = await ensureFirebaseUser(userId);
        const authorLoginId = identity?.loginId ?? loginId;
        const presenceRef = doc(db, 'presence', `${roomKey}_${userId}`);
        const internalSessionId =
            sessionId || `${Date.now()}_${Math.random().toString(36).substr(2, 9)}`;

        await setDoc(
            presenceRef,
            {
                roomName: roomKey, // 규칙이 문서 id와 같은 값인지 검사
                collectionName: getChatRoomCollectionName(roomKey), // 규칙이 방 입장 권한을 찾는 데 사용
                userId: identity?.userId ?? userId,
                nickName: identity?.nickName ?? nickName,
                sessionId: internalSessionId, // 세션 ID 저장
                ...(authorLoginId != null && authorLoginId !== '' && { loginId: authorLoginId }),
                joinedAt: serverTimestamp(),
                lastSeen: serverTimestamp(),
                isOnline: true,
                browserTab: document.visibilityState === 'visible',
            },
            { merge: true }
        ); // merge 옵션으로 기존 데이터 보존
    } catch (error) {
        console.error('채팅방 접속 등록 오류:', error);
        throw error;
    }
};

/**
 * 채팅방에서 사용자 접속 해제 (명시적 퇴장)
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string} userId - 사용자 ID
 * @returns {Promise<void>}
 */
export const leaveChatRoom = async (roomKey, userId) => {
    try {
        const presenceRef = doc(db, 'presence', `${roomKey}_${userId}`);

        // 문서가 존재하는지 먼저 확인
        const presenceDoc = await getDoc(presenceRef);
        if (presenceDoc.exists()) {
            await deleteDoc(presenceRef);

            // 퇴장 시 해당 채팅방의 오래된 접속 정보도 정리
            setTimeout(() => {
                cleanupStalePresence(roomKey).catch(console.error);
            }, 1000); // 1초 후 정리
        } else {
        }
    } catch (error) {
        console.error('채팅방 접속 해제 오류:', error);
        // 퇴장 실패는 치명적이지 않으므로 에러를 던지지 않음
    }
};

/**
 * 사용자의 마지막 활동 시간 업데이트 (heartbeat)
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string} userId - 사용자 ID
 * @returns {Promise<void>}
 */
export const updateUserPresence = async (roomKey, userId) => {
    try {
        const presenceRef = doc(db, 'presence', `${roomKey}_${userId}`);
        const presenceDoc = await getDoc(presenceRef);

        if (presenceDoc.exists()) {
            await updateDoc(presenceRef, {
                lastSeen: serverTimestamp(),
            });
        }
    } catch (error) {
        console.error('사용자 활동 시간 업데이트 오류:', error);
        // heartbeat 실패는 치명적이지 않으므로 에러를 던지지 않음
    }
};

/**
 * 사용자의 온라인 상태를 즉시 변경 (탭 숨김/표시 시 사용)
 * @param {string} roomKey - 채팅방 고정 키
 * @param {string} userId - 사용자 ID
 * @param {boolean} isOnline - 온라인 상태
 * @returns {Promise<void>}
 */
export const updateUserOnlineStatus = async (roomKey, userId, isOnline) => {
    try {
        const presenceRef = doc(db, 'presence', `${roomKey}_${userId}`);
        const presenceDoc = await getDoc(presenceRef);

        if (presenceDoc.exists()) {
            await updateDoc(presenceRef, {
                isOnline: isOnline,
                browserTab: document.visibilityState === 'visible',
                lastSeen: serverTimestamp(),
            });
        }
    } catch (error) {
        console.error('사용자 온라인 상태 업데이트 오류:', error);
    }
};

/**
 * 특정 채팅방의 접속 유저 목록을 실시간으로 구독
 * @param {string} roomKey - 채팅방 고정 키
 * @param {function} onUsersUpdate - 유저 목록 업데이트 콜백
 * @param {function} onError - 에러 처리 콜백
 * @returns {function} - 구독 해제 함수
 */
export const subscribeToRoomUsers = (roomKey, onUsersUpdate, onError) => {
    try {
        const usersQuery = query(
            collection(db, 'presence'),
            where('collectionName', '==', getChatRoomCollectionName(roomKey))
        );

        const unsubscribe = onSnapshot(
            usersQuery,
            (snapshot) => {
                const activeUsers = [];

                snapshot.forEach((doc) => {
                    const userData = doc.data();
                    const now = new Date();
                    const lastSeen = userData.lastSeen?.toDate() || new Date(0);
                    const timeDiff = now - lastSeen;
                    const isRecentlyActive = timeDiff < 2 * 60 * 1000; // 2분 이내 활동

                    // 게스트 사용자(비로그인 사용자) 제외 - userId가 'guest_'로 시작하는 경우 (userId는 숫자 또는 문자열일 수 있음)
                    const userIdStr = userData.userId != null ? String(userData.userId) : '';
                    const isGuestUser = userIdStr.startsWith('guest_');

                    // isOnline 상태와 최근 활동 시간 둘 다 확인하고, 게스트 사용자는 제외
                    if (userData.isOnline === true && isRecentlyActive && !isGuestUser) {
                        activeUsers.push({
                            id: userData.userId,
                            nickName: userData.nickName ?? userData.userName ?? '',
                            loginId: userData.loginId ?? null,
                            sessionId: userData.sessionId,
                            joinedAt: userData.joinedAt,
                            lastSeen: userData.lastSeen,
                        });
                    }
                });

                onUsersUpdate(activeUsers);
            },
            (error) => {
                console.error(`채팅방 ${roomKey} 유저 구독 오류:`, error);
                if (onError) onError(error);
            }
        );

        return unsubscribe;
    } catch (error) {
        console.error('채팅방 유저 구독 설정 오류:', error);
        if (onError) onError(error);
        return null;
    }
};

/**
 * 강제로 모든 채팅방에서 특정 사용자 제거
 * @param {string} userId - 사용자 ID
 * @returns {Promise<void>}
 */
export const forceRemoveUserFromAllRooms = async (userId) => {
    try {
        const presenceQuery = query(collection(db, 'presence'), where('userId', '==', userId));

        const snapshot = await getDocs(presenceQuery);
        const batch = [];

        snapshot.forEach((doc) => {
            batch.push(deleteDoc(doc.ref));
        });

        await Promise.all(batch);
    } catch (error) {
        console.error('사용자 강제 제거 오류:', error);
    }
};

/**
 * 특정 채팅방의 오래된 presence 문서를 정리하는 함수.
 * 규칙상 입장할 수 있는 방의 접속 정보만 읽을 수 있으므로 방 단위로 정리한다.
 * @param {string} roomKey - 채팅방 고정 키
 * @param {number} expireMinutes - 만료 시간 (분, 기본값: 5분)
 * @returns {Promise<void>}
 */
export const cleanupStalePresence = async (roomKey, expireMinutes = 5) => {
    try {
        if (!(await isFirebaseSignedIn())) return;
        const expiredTime = new Date(Date.now() - expireMinutes * 60 * 1000);

        const snapshot = await getDocs(
            query(
                collection(db, 'presence'),
                where('collectionName', '==', getChatRoomCollectionName(roomKey))
            )
        );

        // 클라이언트 측에서 만료 조건 필터링
        const stale = snapshot.docs.filter(
            (doc) => (doc.data().lastSeen?.toDate() || new Date(0)) < expiredTime
        );
        await Promise.all(stale.map((doc) => deleteDoc(doc.ref)));
    } catch (error) {
        console.error(`채팅방 ${roomKey} 접속 정보 정리 오류:`, error);
    }
};
