import { useState, useEffect } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import apiClient from '../../utils/apiClient';
import './UserInfoModal.scss';

const UserInfoModal = ({ isOpen, onClose, userInfo, currentUserId, isOwnProfile = false }) => {
    const { currentUser } = useAuth();
    const [isFollowing, setIsFollowing] = useState(false);
    const [isFollowPending, setIsFollowPending] = useState(false);
    const [showReportModal, setShowReportModal] = useState(false);
    const [reportReason, setReportReason] = useState('');
    const [reportDescription, setReportDescription] = useState('');

    const targetUserId = userInfo?.id;
    const isSelf = isOwnProfile || (currentUser && currentUser.id === targetUserId);

    // 팔로우 상태 조회 (로그인 + 타인일 때만)
    useEffect(() => {
        setIsFollowing(false);
        if (!isOpen || !currentUser || !targetUserId || isSelf) return;
        let ignore = false;
        apiClient
            .get(`/users/${targetUserId}/follow/status`)
            .then(({ data }) => {
                if (!ignore) setIsFollowing(data?.following ?? false);
            })
            .catch((err) => console.error('팔로우 상태 조회 실패:', err));
        return () => {
            ignore = true;
        };
    }, [isOpen, currentUser, targetUserId, isSelf]);

    if (!isOpen || !userInfo) return null;

    // 팔로우/언팔로우 처리
    const handleFollowToggle = async () => {
        if (!currentUser) {
            alert('로그인이 필요합니다.');
            return;
        }
        setIsFollowPending(true);
        try {
            if (isFollowing) {
                await apiClient.delete(`/users/${targetUserId}/follow`);
            } else {
                await apiClient.post(`/users/${targetUserId}/follow`);
            }
            setIsFollowing(!isFollowing);
        } catch (err) {
            alert(err?.response?.data?.message || '처리 중 오류가 발생했습니다.');
        } finally {
            setIsFollowPending(false);
        }
    };

    // 신고 모달 열기
    const handleReportClick = () => {
        setShowReportModal(true);
    };

    // 신고 제출
    const handleReportSubmit = async () => {
        if (!reportReason.trim()) {
            alert('신고 사유를 선택해주세요.');
            return;
        }
        const reportedUserLoginId = userInfo.userId ?? userInfo.loginId;
        if (!reportedUserLoginId || String(reportedUserLoginId).trim() === '') {
            alert('신고 대상 정보를 확인할 수 없습니다.');
            return;
        }

        try {
            await apiClient.post('/reports', {
                reportedUserLoginId: String(reportedUserLoginId).trim(),
                reason: reportReason.trim(),
                description: reportDescription?.trim() || '',
            });
            alert('신고가 접수되었습니다.');
            setShowReportModal(false);
            setReportReason('');
            setReportDescription('');
            onClose();
        } catch (err) {
            const message = err?.response?.data?.message || err?.message || '신고 접수에 실패했습니다.';
            alert(message);
        }
    };

    // 신고 모달 닫기
    const handleReportModalClose = () => {
        setShowReportModal(false);
        setReportReason('');
        setReportDescription('');
    };

    // 모달 배경 클릭 시 닫기
    const handleBackdropClick = (e) => {
        if (e.target === e.currentTarget) {
            onClose();
        }
    };

    return (
        <>
            {/* 사용자 정보 모달 */}
            <div className='user-info-modal-backdrop' onClick={handleBackdropClick}>
                <div className='user-info-modal'>
                    <div className='modal-header'>
                        <h3>사용자 정보</h3>
                        <button className='close-button' onClick={onClose}>
                            닫기
                        </button>
                    </div>

                    <div className='modal-content'>
                        <div className='user-profile-section'>
                            <div className='profile-image'>
                                <img
                                    src={userInfo.profilePhoto || '/img/userProfile-ex.png'}
                                    alt={`${userInfo.nickName}의 프로필`}
                                    onError={(e) => {
                                        e.target.src = '/img/userProfile-ex.png';
                                    }}
                                />
                                <Link
                                    to={`/blog?userId=${userInfo.userId}`}
                                    onClick={() => {
                                        onClose();
                                    }}
                                >
                                    <p>블로그 가기</p>
                                </Link>
                            </div>
                            <div className='user-details'>
                                <h4 className='user-nickname'>{userInfo.nickName}</h4>
                                <p className='user-id'>@{userInfo.userId}</p>
                                {userInfo.userEmail && (
                                    <p className='user-email'>{userInfo.userEmail}</p>
                                )}
                                {userInfo.introduction && (
                                    <p className='user-introduction'>{userInfo.introduction}</p>
                                )}
                                {userInfo.createdAt && (
                                    <div className='user-dates'>
                                        <span className='join-date'>가입일: {userInfo.createdAt}</span>
                                    </div>
                                )}
                            </div>
                        </div>

                        {!isSelf && (
                            <div className='action-buttons'>
                                <button
                                    className={`follow-button ${isFollowing ? 'following' : ''}`}
                                    onClick={handleFollowToggle}
                                    disabled={isFollowPending}
                                >
                                    {isFollowing ? '언팔로우' : '팔로우'}
                                </button>
                                <button className='report-button' onClick={handleReportClick}>
                                    신고하기
                                </button>
                            </div>
                        )}
                        {!isSelf && (
                            <div className='blog-link-area'>
                                <Link
                                    to={`/blog?userId=${userInfo.userId}`}
                                    className='blog-link-btn'
                                >
                                    <img
                                        src='/img/LogBook-Blog-Icon.png'
                                        alt='프로필의 블로그 보러가기'
                                    />
                                    <p className='tooltip'>블로그 가기</p>
                                </Link>
                            </div>
                        )}
                    </div>
                </div>
            </div>

            {/* 신고 모달 */}
            {showReportModal && (
                <div className='report-modal-backdrop' onClick={handleReportModalClose}>
                    <div className='report-modal' onClick={(e) => e.stopPropagation()}>
                        <div className='modal-header'>
                            <h3>사용자 신고</h3>
                            <button className='close-button' onClick={handleReportModalClose}>
                                닫기
                            </button>
                        </div>

                        <div className='modal-content'>
                            <div className='report-target'>
                                <span>
                                    신고 대상: <strong>{userInfo.nickName}</strong>
                                </span>
                            </div>

                            <div className='form-group'>
                                <label>신고 사유 *</label>
                                <select
                                    value={reportReason}
                                    onChange={(e) => setReportReason(e.target.value)}
                                    required
                                >
                                    <option value=''>사유를 선택해주세요</option>
                                    <option value='spam'>스팸/광고</option>
                                    <option value='harassment'>괴롭힘/혐오발언</option>
                                    <option value='inappropriate'>부적절한 내용</option>
                                    <option value='impersonation'>사칭/가짜계정</option>
                                    <option value='other'>기타</option>
                                </select>
                            </div>

                            <div className='form-group'>
                                <label>상세 설명 (선택)</label>
                                <textarea
                                    value={reportDescription}
                                    onChange={(e) => setReportDescription(e.target.value)}
                                    placeholder='신고 사유에 대한 자세한 설명을 입력해주세요.'
                                    rows='4'
                                />
                            </div>

                            <div className='report-buttons'>
                                <button className='cancel-button' onClick={handleReportModalClose}>
                                    취소
                                </button>
                                <button className='submit-button' onClick={handleReportSubmit} type='button'>
                                    신고하기
                                </button>
                            </div>
                        </div>
                    </div>
                </div>
            )}
        </>
    );
};

export default UserInfoModal;
