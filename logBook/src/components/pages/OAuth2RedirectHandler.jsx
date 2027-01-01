import React, { useEffect, useRef } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../../context';
import apiClient from '../../utils/apiClient';
import { decodeToken } from '../../utils/authStorage';

// 서버(CustomOAuth2UserService)가 보내는 오류 코드별 안내
const ERROR_MESSAGES = {
    email_required: '이메일 제공에 동의해야 가입할 수 있습니다.',
    account_blocked: '정지되었거나 삭제된 계정입니다.',
};

const OAuth2RedirectHandler = () => {
    const navigate = useNavigate();
    const location = useLocation();
    const { login } = useAuth();
    const handledRef = useRef(false);

    useEffect(() => {
        if (handledRef.current) return;
        handledRef.current = true;

        const params = new URLSearchParams(location.hash.slice(1));
        const token = params.get('token');

        const completeLogin = async () => {
            const payload = decodeToken(token);
            if (!payload) {
                alert(ERROR_MESSAGES[params.get('error')] || '소셜 로그인에 실패했습니다.');
                navigate('/', { replace: true });
                return;
            }
            try {
                // 토큰에는 id와 역할만 있으므로 닉네임·사진은 프로필 조회로 채움
                const { data: profile } = await apiClient.get(`/users/${payload.sub}`);
                login({ ...profile, token });
                // 토큰이 방문 기록에 남지 않도록 현재 주소를 바꿈
                navigate('/', { replace: true });
            } catch (error) {
                console.error('소셜 로그인 처리 중 오류 발생:', error);
                navigate('/error', { replace: true });
            }
        };
        completeLogin();
    }, [location, login, navigate]);

    return (
        <div
            style={{
                display: 'flex',
                justifyContent: 'center',
                alignItems: 'center',
                height: '100vh',
            }}
        >
            <p>로그인 중입니다. 잠시만 기다려주세요...</p>
        </div>
    );
};

export default OAuth2RedirectHandler;
