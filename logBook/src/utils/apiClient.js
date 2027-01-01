import axios from 'axios';
import { sendAuthEvent } from './sessionSync';
import { getStoredUser, setStoredUser, getTokenRemainingSeconds } from './authStorage';

const apiClient = axios.create({
    baseURL: '/api',
});

// 만료 1시간 전부터 미리 갱신
const REFRESH_BEFORE_SECONDS = 3600;

// 동시에 여러 요청이 와도 갱신은 한 번만 보냄
let refreshPromise = null;
// 서버가 갱신을 거절한 토큰. 만료될 때까지 같은 요청을 반복하지 않기 위해 기억
let rejectedToken = null;

const refreshAccessToken = () => {
    refreshPromise ??= axios
        .post('/api/auth/refresh')
        .then(({ data }) => {
            const user = getStoredUser();
            // 갱신하는 동안 로그아웃했으면 다시 저장하지 않음
            if (user) setStoredUser({ ...user, token: data.token });
            return data.token;
        })
        .finally(() => {
            refreshPromise = null;
        });
    return refreshPromise;
};

/**
 * 요청에 쓸 access 토큰. 만료가 가까우면 갱신한다.
 * 토큰이 만료됐는데 서버가 갱신을 거절하면 모든 탭에서 로그아웃한다.
 * @returns {Promise<string|null>} - 로그인하지 않았으면 null
 */
export const getAccessToken = async () => {
    const token = getStoredUser()?.token;
    if (!token) return null;

    const remaining = getTokenRemainingSeconds(token);
    if (remaining > REFRESH_BEFORE_SECONDS) return token;
    if (remaining > 0 && token === rejectedToken) return token;

    try {
        return await refreshAccessToken();
    } catch (error) {
        const isRejected = error.response?.status === 401;
        if (isRejected) rejectedToken = token;
        if (remaining > 0) return token;
        if (isRejected) sendAuthEvent('logout');
        throw new axios.Cancel(isRejected ? 'Session expired' : 'Token refresh failed');
    }
};

// 요청 인터셉터: 토큰 자동 갱신 및 Authorization 헤더 추가
apiClient.interceptors.request.use(async (config) => {
    const token = await getAccessToken();
    if (token) config.headers.Authorization = `Bearer ${token}`;
    return config;
});

// 응답 인터셉터: 보낸 토큰을 서버가 거절하면(계정 정지·삭제, 서명 키 변경 등) 전역 로그아웃
let isLoggingOut = false;
apiClient.interceptors.response.use(
    (response) => response,
    (error) => {
        // 로그인 실패처럼 토큰 없이 보낸 요청의 401은 로그인 상태와 무관
        if (error.response?.status === 401 && error.config?.headers?.Authorization) {
            if (!isLoggingOut) {
                isLoggingOut = true;
                sendAuthEvent('logout');
                setTimeout(() => {
                    isLoggingOut = false;
                }, 2000);
            }
        }
        return Promise.reject(error);
    },
);

export default apiClient;
