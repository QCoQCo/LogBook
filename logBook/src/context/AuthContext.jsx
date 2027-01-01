import { createContext, useContext, useState, useEffect, useCallback } from 'react';
import { initAuthChannel, addAuthListener, sendAuthEvent } from '../utils/sessionSync';
import {
    getStoredUser,
    setStoredUser,
    clearStoredUser,
    decodeToken,
} from '../utils/authStorage';
import { forceRemoveUserFromAllRooms } from '../utils/chatService';
import { syncFirebaseUser } from '../utils/firebaseAuth';
import apiClient, { getAccessToken } from '../utils/apiClient';

// JWT payload에서 역할 추출. auth 클레임은 "ROLE_USER,FACTOR_PASSWORD"처럼 여러 권한일 수 있음
const getRoleFromToken = (token) => {
    const authorities = decodeToken(token)?.auth?.split(',') ?? [];
    return ['ADMIN', 'USER', 'GUEST'].find((role) => authorities.includes(`ROLE_${role}`)) ?? null;
};

// 저장된 사용자 객체에 role이 없으면 JWT에서 채움 (관리자 로그인 시 토글 기본값 반영)
const ensureUserRole = (user) => {
    if (!user) return user;
    if (user.role != null && user.role !== '') return user;
    const roleFromToken = getRoleFromToken(user.token);
    return { ...user, role: roleFromToken ?? 'USER' };
};

// AuthContext 생성
const AuthContext = createContext(null);

export const AuthProvider = ({ children }) => {
    const [currentUser, setCurrentUser] = useState(null);
    // 로그인 사용자의 역할을 화면에서만 USER/ADMIN으로 전환 (테스트·데모용)
    const [roleOverride, setRoleOverride] = useState(null);
    const [isAuthReady, setIsAuthReady] = useState(false);

    useEffect(() => {
        try {
            initAuthChannel();
        } catch (e) {}
        const initializeUser = async () => {
            if (getStoredUser()) {
                try {
                    // 토큰이 만료됐으면 refresh 쿠키로 갱신하고, 서버가 거절하면 logout 이벤트로 정리됨
                    await getAccessToken();
                } catch (e) {
                    console.warn('토큰 갱신 실패:', e.message);
                }
            }
            setCurrentUser(ensureUserRole(getStoredUser()));
            setIsAuthReady(true);
        };

        const unsub = addAuthListener((data) => {
            if (!data || !data.type) return;
            if (data.type === 'login' && data.payload) {
                setCurrentUser(ensureUserRole(data.payload));
            }
            if (data.type === 'logout') {
                clearStoredUser();
                setCurrentUser(null);
                setRoleOverride(null);
            }
        });

        // 로그아웃 이벤트를 놓치지 않도록 리스너를 등록한 뒤에 시작
        initializeUser();

        return () => {
            try {
                unsub && unsub();
            } catch (e) {}
        };
    }, []);

    // Firestore 규칙이 사용자를 확인할 수 있도록 Firebase 로그인 상태를 맞춤
    useEffect(() => {
        if (!isAuthReady) return;
        const user = currentUser
            ? { id: currentUser.id, loginId: currentUser.loginId, nickName: currentUser.nickName }
            : null;
        syncFirebaseUser(user).catch((error) => console.warn('Firebase 로그인 오류:', error));
    }, [isAuthReady, currentUser?.id, currentUser?.loginId, currentUser?.nickName]);

    const login = useCallback((payload) => {
        const userWithRole = ensureUserRole(payload);
        setStoredUser(userWithRole);
        setCurrentUser(userWithRole);
        sendAuthEvent('login', userWithRole);
    }, []);

    // 로그인한 사용자 정보 일부 갱신 (프로필 사진·닉네임 등 수정 후 헤더/모달 반영용)
    const updateCurrentUser = useCallback(
        (updates) => {
            // 화면 상태의 토큰은 갱신 전 값일 수 있으므로 저장된 값에 합침
            const stored = getStoredUser();
            if (!stored || !updates || Object.keys(updates).length === 0) return;
            login({ ...stored, ...updates });
        },
        [login],
    );

    /** 역할을 DB에 반영하고 새 토큰으로 갱신. (관리자만 성공, 비관리자는 403) */
    const updateRoleInBackend = useCallback(async (role) => {
        if (role !== 'USER' && role !== 'ADMIN') return;
        try {
            const { data } = await apiClient.patch('/users/me/role', { role });
            login({ ...data.user, token: data.token });
            setRoleOverride(null);
            return { ok: true };
        } catch (err) {
            if (err?.response?.status === 403) {
                // roleOverride를 설정하지 않음: JWT에 ADMIN이 없으면 /admin/** API가 403을 반환하므로
                // UI에서만 ADMIN처럼 보이게 하면 관리자 페이지 접근 시 모든 API가 Forbidden 됨
                return { ok: false, message: '역할 변경은 관리자만 가능합니다.' };
            }
            return {
                ok: false,
                message: err?.response?.data?.message || '역할 변경에 실패했습니다.',
            };
        }
    }, [login]);

    const logout = useCallback(async () => {
        // 서버의 refresh 세션 폐기. 둘 중 하나가 실패해도 이 브라우저에서는 로그아웃
        const results = await Promise.allSettled([
            apiClient.post('/auth/logout'),
            // Firestore에 연결할 수 없으면 응답이 오지 않으므로 오래 기다리지 않음
            currentUser?.id &&
                Promise.race([
                    forceRemoveUserFromAllRooms(currentUser.id),
                    new Promise((resolve) => setTimeout(resolve, 3000)),
                ]),
        ]);
        results
            .filter((result) => result.status === 'rejected')
            .forEach((result) => console.error('로그아웃 처리 오류:', result.reason));

        clearStoredUser();
        setCurrentUser(null);
        setRoleOverride(null);
        sendAuthEvent('logout');
    }, [currentUser?.id]);

    // 실제 권한: 오버라이드가 있으면 그대로, 없으면 currentUser.role, 없으면 'USER'
    const effectiveRole = roleOverride ?? currentUser?.role ?? 'USER';

    const value = {
        currentUser,
        isLogin: !!currentUser,
        isAuthReady,
        effectiveRole,
        setRoleOverride,
        updateRoleInBackend,
        login,
        logout,
        updateCurrentUser,
    };

    return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};

export const useAuth = () => {
    const ctx = useContext(AuthContext);
    if (!ctx) throw new Error('useAuth must be used within AuthProvider');
    return ctx;
};
