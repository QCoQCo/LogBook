// 로그인 사용자 정보(access 토큰 포함) 저장소. 모든 탭이 같은 값을 보도록 localStorage 한 곳만 쓴다.
const STORAGE_KEY = 'logbook_current_user';

export const getStoredUser = () => {
    try {
        return JSON.parse(localStorage.getItem(STORAGE_KEY));
    } catch {
        return null;
    }
};

export const setStoredUser = (user) => {
    try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(user));
    } catch {
        // 저장소를 쓸 수 없으면 새로고침 전까지만 로그인 유지
    }
};

export const clearStoredUser = () => {
    try {
        localStorage.removeItem(STORAGE_KEY);
    } catch {
        // ignore
    }
};

/** 로그인한 사용자의 DB id. 로그인하지 않았으면 null */
export const getCurrentUserId = () => getStoredUser()?.id ?? null;

/** JWT payload 해석 (UTF-8 호환). 형식이 잘못되면 null */
export const decodeToken = (token) => {
    try {
        const base64 = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
        const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
        return JSON.parse(new TextDecoder().decode(bytes));
    } catch {
        return null;
    }
};

/** 토큰 만료까지 남은 시간(초). 해석할 수 없으면 0 */
export const getTokenRemainingSeconds = (token) =>
    (decodeToken(token)?.exp ?? 0) - Math.floor(Date.now() / 1000);
