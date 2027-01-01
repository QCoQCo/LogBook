import { createContext, useContext, useState, useRef, useCallback, useMemo } from 'react';
import apiClient from '../utils/apiClient';

// UserDataContext 생성
const UserDataContext = createContext();

// 공통 유틸리티 함수들
const isGuestUser = (userId) => {
    return !userId || (typeof userId === 'string' && userId.startsWith('guest_'));
};

// 한 번에 조회할 수 있는 최대 인원 (서버 제한과 같음)
const MAX_USERS_PER_REQUEST = 100;

export const UserDataProvider = ({ children }) => {
    // 화면에 필요해서 조회한 사용자들
    const [userData, setUserData] = useState([]);
    const requestedKeysRef = useRef(new Set()); // 이미 요청한 식별자 (중복 요청 방지)

    // id(숫자) 또는 loginId(문자열) 목록으로 사용자 조회
    const loadUsers = useCallback(async (keys) => {
        const newKeys = [...new Set(keys)].filter(
            (key) => !isGuestUser(key) && !requestedKeysRef.current.has(String(key))
        );
        newKeys.forEach((key) => requestedKeysRef.current.add(String(key)));

        for (let i = 0; i < newKeys.length; i += MAX_USERS_PER_REQUEST) {
            const chunk = newKeys.slice(i, i + MAX_USERS_PER_REQUEST);
            const ids = chunk.filter((key) => typeof key === 'number');
            const loginIds = chunk.filter((key) => typeof key !== 'number');
            try {
                const { data } = await apiClient.get('/users', {
                    params: { ids: ids.join(','), loginIds: loginIds.join(',') },
                });
                // 프론트 호환: userId(loginId)로 검색하므로 userId 필드 추가
                const users = data.map((u) => ({ ...u, userId: u.loginId }));
                setUserData((prev) => [
                    ...prev.filter((p) => !users.some((u) => u.id === p.id)),
                    ...users,
                ]);
            } catch (error) {
                chunk.forEach((key) => requestedKeysRef.current.delete(String(key))); // 다음에 다시 시도
                console.error('사용자 데이터 로드 실패:', error);
            }
        }
    }, []);

    // 사용자 데이터를 Map으로 변환하여 검색 성능 향상
    const userDataMap = useMemo(() => {
        const map = new Map();
        userData.forEach((user) => {
            // userId(loginId)로 인덱싱
            if (user.userId) {
                map.set(user.userId, user);
            }
            // id(DB PK)로도 인덱싱 (헤더 등에서 currentUser.id로 조회)
            if (user.id != null) {
                map.set(user.id, user);
            }
            // nickName으로도 인덱싱 (중복 허용)
            if (user.nickName && !map.has(user.nickName)) {
                map.set(user.nickName, user);
            }
        });
        return map;
    }, [userData]);

    // userId 또는 nickName으로 사용자 프로필 사진 가져오기 (백엔드 nickName과 동일)
    const getUserProfilePhoto = useCallback(
        (userId, nickName) => {
            // 게스트 사용자인 경우 null 반환
            if (isGuestUser(userId)) {
                return null;
            }

            // Map을 사용하여 O(1) 검색
            const user = userDataMap.get(userId) || userDataMap.get(nickName);
            return user?.profilePhoto || null;
        },
        [userDataMap]
    );

    // 사용자 정보 전체 가져오기 (백엔드 nickName과 동일)
    const getUserInfo = useCallback(
        (userId, nickName) => {
            // 게스트 사용자인 경우 null 반환
            if (isGuestUser(userId)) {
                return null;
            }

            // Map을 사용하여 O(1) 검색
            return userDataMap.get(userId) || userDataMap.get(nickName) || null;
        },
        [userDataMap]
    );

    // 사용자 캐시 갱신 (프로필 수정 등으로 한 명의 데이터만 반영할 때)
    const updateUserInCache = useCallback((identifier, updates) => {
        if (updates == null || Object.keys(updates).length === 0) return;
        setUserData((prev) =>
            prev.map((u) => {
                const match =
                    u.id === identifier || u.userId === identifier || u.loginId === identifier;
                return match ? { ...u, ...updates } : u;
            })
        );
    }, []);

    // 사용자 데이터 관련 값들
    const userDataValues = useMemo(
        () => ({
            loadUsers,
            getUserProfilePhoto,
            getUserInfo,
            updateUserInCache,
        }),
        [loadUsers, getUserProfilePhoto, getUserInfo, updateUserInCache]
    );

    return <UserDataContext.Provider value={userDataValues}>{children}</UserDataContext.Provider>;
};

export const useUserData = () => {
    const context = useContext(UserDataContext);
    if (!context) {
        throw new Error('useUserData must be used within a UserDataProvider');
    }
    return context;
};
