package com.skull.logbook.service;

import com.skull.logbook.constant.Role;
import com.skull.logbook.dto.CreateChatRoomRequestDto;
import com.skull.logbook.dto.UpdateChatRoomRequestDto;
import com.skull.logbook.entity.ChatRoom;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.ChatRoomRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRoomService {

    // 비로그인 사용자가 읽을 수 있는 방의 키 (프론트 chatService.js의 GUEST_ROOM_KEY, firestore.rules와 동일)
    private static final String GUEST_ROOM_KEY = "일반 채팅방";

    // 비공개방 비밀번호가 4자리이므로 대입 공격 방지
    private static final int MAX_PASSWORD_ATTEMPTS = 5;
    private static final long PASSWORD_LOCK_MILLIS = 5 * 60 * 1000L;

    // 프론트 채팅방 모달의 입력 제한과 동일
    private static final int MAX_NAME_LENGTH = 30;
    private static final int PASSWORD_LENGTH = 4;
    private static final int MIN_CAPACITY = 2;
    private static final int MAX_CAPACITY = 500;
    private static final int MAX_DESCRIPTION_LENGTH = 100;

    private final ChatRoomRepository chatRoomRepository;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final FirebaseService firebaseService;

    private final Map<String, PasswordAttempts> passwordAttempts = new ConcurrentHashMap<>();

    public List<ChatRoom> findAllByOrderByIdAsc() {
        return chatRoomRepository.findAllByOrderByIdAsc();
    }

    /** 기존 채팅방을 Firestore 접근 정보에 반영. 실패해도 규칙이 차단 쪽으로 동작하므로 서버는 계속 기동한다. */
    @EventListener(ApplicationReadyEvent.class)
    public void syncRoomAccess() {
        if (!firebaseService.isEnabled()) {
            return;
        }
        try {
            Map<String, FirebaseService.RoomAccess> rooms = new LinkedHashMap<>();
            for (ChatRoom room : chatRoomRepository.findAllByOrderByIdAsc()) {
                FirebaseService.RoomAccess access = toRoomAccess(room);
                // 예전에 만들어진 이름 충돌 방은 비공개 쪽을 우선해 메시지가 노출되지 않게 함
                rooms.merge(access.collectionName(), access, (a, b) -> new FirebaseService.RoomAccess(
                        a.collectionName(), a.name(), a.isPrivate() || b.isPrivate(), false));
            }
            firebaseService.saveRoomAccess(List.copyOf(rooms.values()));
            log.info("채팅방 접근 정보 동기화 완료: {}개", rooms.size());
        } catch (RuntimeException e) {
            log.error("채팅방 접근 정보 동기화 실패", e);
        }
    }

    @Transactional
    public ChatRoom createRoom(String creatorLoginId, CreateChatRoomRequestDto dto) {
        User creator = userService.getUserByLoginId(creatorLoginId);
        String name = requireAvailableName(dto.getName(), 0L);
        int capacity = dto.getCapacity() != null && dto.getCapacity() > 0 ? dto.getCapacity() : 50;
        boolean isPrivate = Boolean.TRUE.equals(dto.getIsPrivate());
        String encodedPassword = null;
        if (isPrivate && dto.getPassword() != null && !dto.getPassword().isEmpty()) {
            encodedPassword = passwordEncoder.encode(dto.getPassword());
        }

        ChatRoom room = ChatRoom.builder()
                .name(name)
                .roomKey(UUID.randomUUID().toString().replace("-", ""))
                .admin(creator.getNickName())
                .loginId(creator.getLoginId())
                .isSystem(false)
                .description(dto.getDescription() != null ? dto.getDescription() : "")
                .capacity(capacity)
                .currentUsers(0)
                .isPrivate(isPrivate)
                .password(encodedPassword)
                .build();
        ChatRoom saved = chatRoomRepository.save(room);

        // Firestore 저장이 실패하면 예외로 방 생성도 롤백되어, 메시지를 쓸 수 없는 방이 남지 않음
        if (firebaseService.isEnabled()) {
            firebaseService.saveRoomAccess(List.of(toRoomAccess(saved)));
            if (isPrivate) {
                firebaseService.addRoomMember(FirebaseService.collectionName(saved.getRoomKey()), creator.getId());
            }
        }
        return saved;
    }

    /**
     * 채팅방 이름, 설명, 정원, 공개 여부, 비밀번호 수정. 일반 방은 만든 사람, 기본 방은 관리자만 가능.
     * 비공개로 바꾸거나 비밀번호를 바꾸면 다른 사람의 입장 기록을 지워 새 비밀번호를 입력해야 들어올 수 있게 한다.
     */
    @Transactional
    public ChatRoom updateRoom(Long roomId, String requesterLoginId, UpdateChatRoomRequestDto dto) {
        ChatRoom room = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));
        User requester = userService.getUserByLoginId(requesterLoginId);
        requireEditable(room, requester);

        String name = room.getName();
        if (dto.getName() != null && !dto.getName().trim().equals(name)) {
            name = requireAvailableName(dto.getName(), roomId);
        }
        String description = dto.getDescription() != null ? dto.getDescription().trim() : room.getDescription();
        if (dto.getDescription() != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("설명은 " + MAX_DESCRIPTION_LENGTH + "자 이하로 입력해주세요.");
        }
        Integer capacity = dto.getCapacity() != null ? dto.getCapacity() : room.getCapacity();
        if (dto.getCapacity() != null && (capacity < MIN_CAPACITY || capacity > MAX_CAPACITY)) {
            throw new IllegalArgumentException("최대 인원은 " + MIN_CAPACITY + "~" + MAX_CAPACITY + "명이어야 합니다.");
        }

        boolean wasPrivate = Boolean.TRUE.equals(room.getIsPrivate());
        boolean isPrivate = dto.getIsPrivate() != null ? dto.getIsPrivate() : wasPrivate;
        if (isPrivate && GUEST_ROOM_KEY.equals(room.getRoomKey())) {
            throw new IllegalArgumentException("비로그인 사용자도 보는 채팅방이라 비공개로 바꿀 수 없습니다.");
        }
        boolean passwordChanged = isPrivate && dto.getPassword() != null && !dto.getPassword().isEmpty();
        String password = null;
        if (passwordChanged) {
            if (dto.getPassword().length() != PASSWORD_LENGTH) {
                throw new IllegalArgumentException("비밀번호는 " + PASSWORD_LENGTH + "자리로 입력해주세요.");
            }
            password = passwordEncoder.encode(dto.getPassword());
        } else if (isPrivate) {
            if (!wasPrivate) {
                throw new IllegalArgumentException("비공개로 바꾸려면 비밀번호를 입력해주세요.");
            }
            password = room.getPassword();
        }

        room.updateSettings(name, description, capacity, isPrivate, password);
        ChatRoom saved = chatRoomRepository.saveAndFlush(room);

        // Firestore 반영이 실패하면 예외로 DB 변경도 롤백됨. 중간에 실패해도 방이 더 열리지 않는 순서로 처리한다.
        if (firebaseService.isEnabled() && (isPrivate != wasPrivate || passwordChanged)) {
            String collectionName = FirebaseService.collectionName(room.getRoomKey());
            if (isPrivate) {
                // 수정한 사람은 먼저 등록해 대화가 끊기지 않게 함
                firebaseService.addRoomMember(collectionName, requester.getId());
            }
            firebaseService.saveRoomAccess(List.of(toRoomAccess(saved)));
            if (isPrivate) {
                firebaseService.removeOtherRoomMembers(collectionName, requester.getId());
            }
        }
        return saved;
    }

    private void requireEditable(ChatRoom room, User requester) {
        if (Boolean.TRUE.equals(room.getIsSystem())) {
            if (requester.getRole() != Role.ADMIN) {
                throw new IllegalArgumentException("기본 채팅방은 관리자만 수정할 수 있습니다.");
            }
        } else if (!requester.getLoginId().equals(room.getLoginId())) {
            throw new IllegalArgumentException("본인이 생성한 채팅방만 수정할 수 있습니다.");
        }
    }

    public void deleteRoom(Long roomId, String requesterLoginId) {
        ChatRoom room = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));
        if (!room.getLoginId().equals(requesterLoginId)) {
            throw new IllegalArgumentException("본인이 생성한 채팅방만 삭제할 수 있습니다.");
        }
        delete(room);
    }

    /** 관리자: 만든 사람과 관계없이 삭제 */
    public void deleteRoomByAdmin(Long roomId) {
        delete(chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다.")));
    }

    private void delete(ChatRoom room) {
        if (Boolean.TRUE.equals(room.getIsSystem())) {
            throw new IllegalArgumentException("기본 채팅방은 삭제할 수 없습니다.");
        }
        chatRoomRepository.delete(room);

        if (firebaseService.isEnabled()) {
            try {
                firebaseService.deleteRoomData(room.getRoomKey(), FirebaseService.collectionName(room.getRoomKey()));
            } catch (RuntimeException e) {
                // 방은 이미 삭제됨. 접근 정보가 남으면 규칙이 계속 허용하므로 로그로 남겨 수동 정리
                log.error("채팅방 Firestore 데이터 정리 실패: {}", room.getName(), e);
            }
        }
    }

    /**
     * 비공개방 비밀번호 검증. 비밀번호는 DB에 해시 또는 평문(시드) 저장 가능.
     * 성공하면 Firestore에 입장 권한을 기록한다.
     */
    public boolean validatePassword(Long roomId, String inputPassword, Long userId) {
        if (inputPassword == null) {
            inputPassword = "";
        }
        ChatRoom room = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));
        if (!room.getIsPrivate()) {
            return true;
        }

        String attemptKey = userId + ":" + roomId;
        // 동시에 여러 번 보내도 제한을 넘지 못하도록, 비밀번호를 비교하기 전에 시도 횟수부터 늘린다
        passwordAttempts.compute(attemptKey, (key, old) -> {
            if (old != null && old.isLocked()) {
                throw new IllegalArgumentException("비밀번호 시도 횟수를 초과했습니다. 잠시 후 다시 시도해주세요.");
            }
            return old == null ? PasswordAttempts.first() : old.next();
        });

        if (!matchesPassword(room.getPassword(), inputPassword)) {
            return false;
        }

        passwordAttempts.remove(attemptKey);
        if (firebaseService.isEnabled()) {
            firebaseService.addRoomMember(FirebaseService.collectionName(room.getRoomKey()), userId);
        }
        return true;
    }

    private boolean matchesPassword(String stored, String inputPassword) {
        if (stored == null) {
            return false;
        }
        if (stored.startsWith("$2")) {
            return passwordEncoder.matches(inputPassword, stored);
        }
        return stored.equals(inputPassword);
    }

    // 저장 위치는 키로 나뉘므로 이름은 목록에서 헷갈리지 않게 같은 이름만 막음
    private String requireAvailableName(String input, Long ownRoomId) {
        String name = input != null ? input.trim() : "";
        if (name.isEmpty()) {
            throw new IllegalArgumentException("채팅방 이름을 입력해주세요.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("채팅방 이름은 " + MAX_NAME_LENGTH + "자 이하로 입력해주세요.");
        }
        if (chatRoomRepository.existsByNameAndIdNot(name, ownRoomId)) {
            throw new IllegalArgumentException("이미 같은 이름의 채팅방이 있습니다.");
        }
        return name;
    }

    private FirebaseService.RoomAccess toRoomAccess(ChatRoom room) {
        boolean isPrivate = Boolean.TRUE.equals(room.getIsPrivate());
        return new FirebaseService.RoomAccess(
                FirebaseService.collectionName(room.getRoomKey()),
                room.getName(),
                isPrivate,
                !isPrivate && GUEST_ROOM_KEY.equals(room.getRoomKey()));
    }

    private record PasswordAttempts(int failures, long lockedUntil) {
        static PasswordAttempts first() {
            return new PasswordAttempts(1, 0L);
        }

        // 잠금이 끝난 뒤 다시 틀리면 횟수를 처음부터 센다
        PasswordAttempts next() {
            if (lockedUntil != 0L) {
                return first();
            }
            int count = failures + 1;
            return count >= MAX_PASSWORD_ATTEMPTS
                    ? new PasswordAttempts(count, System.currentTimeMillis() + PASSWORD_LOCK_MILLIS)
                    : new PasswordAttempts(count, 0L);
        }

        boolean isLocked() {
            return lockedUntil > System.currentTimeMillis();
        }
    }
}
