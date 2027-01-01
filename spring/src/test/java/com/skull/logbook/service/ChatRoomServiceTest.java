package com.skull.logbook.service;

import com.skull.logbook.constant.Role;
import com.skull.logbook.dto.CreateChatRoomRequestDto;
import com.skull.logbook.dto.UpdateChatRoomRequestDto;
import com.skull.logbook.entity.ChatRoom;
import com.skull.logbook.entity.User;
import com.skull.logbook.repository.ChatRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatRoomServiceTest {

    private static final String VIP_COLLECTION = "chatroom_vip_라운지_messages";

    private ChatRoomRepository repository;
    private UserService userService;
    private FirebaseService firebaseService;
    private ChatRoomService service;

    private final ChatRoom general = room(1L, "일반 채팅방", false, null, true);
    private final ChatRoom vip = room(4L, "VIP 라운지", true, "0000", true);

    @BeforeEach
    void setUp() {
        repository = mock(ChatRoomRepository.class);
        userService = mock(UserService.class);
        firebaseService = mock(FirebaseService.class);
        when(firebaseService.isEnabled()).thenReturn(true);
        when(repository.findAllByOrderByIdAsc()).thenReturn(List.of(general, vip));
        when(repository.findById(4L)).thenReturn(Optional.of(vip));
        when(repository.save(any(ChatRoom.class))).thenAnswer(call -> call.getArgument(0));
        when(repository.saveAndFlush(any(ChatRoom.class))).thenAnswer(call -> call.getArgument(0));
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenAnswer(call -> "$2" + call.getArgument(0));
        service = new ChatRoomService(repository, userService, encoder, firebaseService);
    }

    @Test
    void correctPasswordGrantsRoomAccess() {
        assertThat(service.validatePassword(4L, "0000", 7L)).isTrue();

        verify(firebaseService).addRoomMember(VIP_COLLECTION, 7L);
    }

    @Test
    void wrongPasswordDoesNotGrantAccess() {
        assertThat(service.validatePassword(4L, "1111", 7L)).isFalse();

        verify(firebaseService, never()).addRoomMember(anyString(), anyLong());
    }

    @Test
    void locksAfterTooManyWrongPasswords() {
        for (int i = 0; i < 5; i++) {
            assertThat(service.validatePassword(4L, "1111", 7L)).isFalse();
        }

        assertThatThrownBy(() -> service.validatePassword(4L, "0000", 7L))
                .isInstanceOf(IllegalArgumentException.class);
        verify(firebaseService, never()).addRoomMember(anyString(), anyLong());

        // 다른 사용자는 영향받지 않음
        assertThat(service.validatePassword(4L, "0000", 8L)).isTrue();
    }

    @Test
    void concurrentGuessesCannotExceedAttemptLimit() {
        AtomicInteger checked = new AtomicInteger();

        IntStream.range(0, 50).parallel().forEach(i -> {
            try {
                service.validatePassword(4L, "1111", 7L);
                checked.incrementAndGet();
            } catch (IllegalArgumentException locked) {
                // 제한 횟수를 넘긴 시도
            }
        });

        assertThat(checked.get()).isEqualTo(5);
    }

    @Test
    void rejectsBlankLongOrDuplicateName() {
        givenUser("user", 7L, Role.USER);
        when(repository.existsByNameAndIdNot("VIP 라운지", 0L)).thenReturn(true);

        for (String name : List.of("  ", "가".repeat(31), " VIP 라운지 ")) {
            assertThatThrownBy(() -> service.createRoom("user", createRequest(name, false)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verify(repository, never()).save(any());
    }

    @Test
    void createdRoomIsStoredUnderItsOwnKeyNotItsName() {
        givenUser("user", 7L, Role.USER);

        // 이름에서 특수문자를 빼면 기존 방과 같아지지만 키가 다르므로 섞이지 않음
        ChatRoom created = service.createRoom("user", createRequest("VIP 라운지!", true));

        assertThat(created.getRoomKey()).matches("[0-9a-f]{32}");
        String collection = "chatroom_" + created.getRoomKey() + "_messages";
        verify(firebaseService).saveRoomAccess(List.of(new FirebaseService.RoomAccess(
                collection, "VIP 라운지!", true, false)));
        verify(firebaseService).addRoomMember(collection, 7L);
    }

    @Test
    void renamedRoomKeepsItsStorageLocation() {
        ChatRoom own = ownRoom(true, "$2old");
        givenUser("owner", 7L, Role.USER);

        service.updateRoom(5L, "owner", rename(" 새 이름 "));

        assertThat(own.getName()).isEqualTo("새 이름");
        assertThat(own.getRoomKey()).isEqualTo("내 방");
        // 이름만 바꾸면 참여자의 입장 기록은 그대로
        verify(firebaseService, never()).removeOtherRoomMembers(anyString(), anyLong());

        service.updateRoom(5L, "owner", updateRequest(null, null, true, "9876"));
        verify(firebaseService).removeOtherRoomMembers("chatroom_내_방_messages", 7L);

        service.deleteRoom(5L, "owner");
        verify(firebaseService).deleteRoomData("내 방", "chatroom_내_방_messages");
    }

    @Test
    void rejectsRenameToExistingOrInvalidNameButAllowsUnchangedName() {
        ChatRoom own = ownRoom(false, null);
        givenUser("owner", 7L, Role.USER);
        when(repository.existsByNameAndIdNot("VIP 라운지", 5L)).thenReturn(true);

        for (String name : List.of("  ", "가".repeat(31), "VIP 라운지")) {
            assertThatThrownBy(() -> service.updateRoom(5L, "owner", rename(name)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verify(repository, never()).saveAndFlush(any());

        service.updateRoom(5L, "owner", rename("내 방"));
        assertThat(own.getName()).isEqualTo("내 방");
    }

    @Test
    void renamedGuestRoomStaysGuestReadableAndPublic() {
        when(repository.findById(1L)).thenReturn(Optional.of(general));
        givenUser("admin", 1L, Role.ADMIN);

        service.updateRoom(1L, "admin", rename("로비"));
        assertThatThrownBy(() -> service.updateRoom(1L, "admin", updateRequest(null, null, true, "1234")))
                .isInstanceOf(IllegalArgumentException.class);

        service.syncRoomAccess();
        verify(firebaseService).saveRoomAccess(List.of(
                new FirebaseService.RoomAccess("chatroom_일반_채팅방_messages", "로비", false, true),
                new FirebaseService.RoomAccess(VIP_COLLECTION, "VIP 라운지", true, false)));
    }

    @Test
    void syncMarksOnlyGeneralRoomGuestReadableAndKeepsCollidingRoomPrivate() {
        ChatRoom collision = room(9L, "VIP 라운지!", false, null, false);
        when(repository.findAllByOrderByIdAsc()).thenReturn(List.of(general, vip, collision));

        service.syncRoomAccess();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FirebaseService.RoomAccess>> captor = ArgumentCaptor.forClass(List.class);
        verify(firebaseService).saveRoomAccess(captor.capture());
        assertThat(captor.getValue()).containsExactly(
                new FirebaseService.RoomAccess("chatroom_일반_채팅방_messages", "일반 채팅방", false, true),
                new FirebaseService.RoomAccess(VIP_COLLECTION, "VIP 라운지", true, false));
    }

    @Test
    void deletingRoomCleansFirestore() {
        ChatRoom own = room(5L, "내 방", false, null, false);
        when(repository.findById(5L)).thenReturn(Optional.of(own));

        service.deleteRoom(5L, "owner");

        verify(repository).delete(own);
        verify(firebaseService).deleteRoomData("내 방", "chatroom_내_방_messages");
    }

    @Test
    void adminDeletesOthersRoomButNotSystemRoom() {
        ChatRoom other = ownRoom(false, null);

        service.deleteRoomByAdmin(5L);
        verify(repository).delete(other);
        verify(firebaseService).deleteRoomData("내 방", "chatroom_내_방_messages");

        assertThatThrownBy(() -> service.deleteRoomByAdmin(4L)).isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).delete(vip);
    }

    @Test
    void ownerEditsDescriptionAndCapacityWithoutTouchingAccess() {
        ChatRoom own = ownRoom(true, "$2old");
        givenUser("owner", 7L, Role.USER);

        service.updateRoom(5L, "owner", updateRequest("새 설명", 10, null, ""));

        assertThat(own.getDescription()).isEqualTo("새 설명");
        assertThat(own.getCapacity()).isEqualTo(10);
        assertThat(own.getIsPrivate()).isTrue();
        assertThat(own.getPassword()).isEqualTo("$2old");
        verify(firebaseService, never()).saveRoomAccess(any());
        verify(firebaseService, never()).removeOtherRoomMembers(anyString(), anyLong());
    }

    @Test
    void changingPasswordRevokesEveryoneButEditor() {
        ChatRoom own = ownRoom(true, "$2old");
        givenUser("owner", 7L, Role.USER);

        service.updateRoom(5L, "owner", updateRequest(null, null, true, "9876"));

        assertThat(own.getPassword()).isEqualTo("$29876");
        InOrder order = inOrder(firebaseService);
        order.verify(firebaseService).addRoomMember("chatroom_내_방_messages", 7L);
        order.verify(firebaseService).saveRoomAccess(any());
        order.verify(firebaseService).removeOtherRoomMembers("chatroom_내_방_messages", 7L);
    }

    @Test
    void makingRoomPrivateRequiresPassword() {
        ChatRoom own = ownRoom(false, null);
        givenUser("owner", 7L, Role.USER);

        assertThatThrownBy(() -> service.updateRoom(5L, "owner", updateRequest(null, null, true, "")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateRoom(5L, "owner", updateRequest(null, null, true, "123")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(own.getIsPrivate()).isFalse();

        service.updateRoom(5L, "owner", updateRequest(null, null, true, "1234"));
        verify(firebaseService).saveRoomAccess(List.of(new FirebaseService.RoomAccess(
                "chatroom_내_방_messages", "내 방", true, false)));
        verify(firebaseService).removeOtherRoomMembers("chatroom_내_방_messages", 7L);
    }

    @Test
    void makingRoomPublicClearsPasswordAndOpensAccess() {
        ChatRoom own = ownRoom(true, "$2old");
        givenUser("owner", 7L, Role.USER);

        service.updateRoom(5L, "owner", updateRequest(null, null, false, "9876"));

        assertThat(own.getIsPrivate()).isFalse();
        assertThat(own.getPassword()).isNull();
        verify(firebaseService).saveRoomAccess(List.of(new FirebaseService.RoomAccess(
                "chatroom_내_방_messages", "내 방", false, false)));
    }

    @Test
    void onlyOwnerEditsUserRoomAndOnlyAdminEditsSystemRoom() {
        ownRoom(false, null);
        givenUser("other", 8L, Role.ADMIN);
        givenUser("owner", 7L, Role.USER);

        assertThatThrownBy(() -> service.updateRoom(5L, "other", updateRequest("x", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        // 시드 방의 loginId와 같아도 관리자가 아니면 수정 불가
        assertThatThrownBy(() -> service.updateRoom(4L, "owner", updateRequest("x", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).saveAndFlush(any());

        service.updateRoom(4L, "other", updateRequest("관리자 수정", null, null, null));
        assertThat(vip.getDescription()).isEqualTo("관리자 수정");
    }

    @Test
    void rejectsPrivateGeneralRoomAndOutOfRangeValues() {
        when(repository.findById(1L)).thenReturn(Optional.of(general));
        givenUser("admin", 1L, Role.ADMIN);

        for (UpdateChatRoomRequestDto dto : List.of(
                updateRequest(null, null, true, "1234"),
                updateRequest(null, 1, null, null),
                updateRequest(null, 501, null, null),
                updateRequest("가".repeat(101), null, null, null))) {
            assertThatThrownBy(() -> service.updateRoom(1L, "admin", dto))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verify(repository, never()).saveAndFlush(any());
    }

    private ChatRoom ownRoom(boolean isPrivate, String password) {
        ChatRoom own = room(5L, "내 방", isPrivate, password, false);
        when(repository.findById(5L)).thenReturn(Optional.of(own));
        return own;
    }

    private void givenUser(String loginId, Long id, Role role) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.getLoginId()).thenReturn(loginId);
        when(user.getNickName()).thenReturn(loginId);
        when(user.getRole()).thenReturn(role);
        when(userService.getUserByLoginId(loginId)).thenReturn(user);
    }

    private static UpdateChatRoomRequestDto rename(String name) {
        UpdateChatRoomRequestDto dto = new UpdateChatRoomRequestDto();
        dto.setName(name);
        return dto;
    }

    private static UpdateChatRoomRequestDto updateRequest(
            String description, Integer capacity, Boolean isPrivate, String password) {
        UpdateChatRoomRequestDto dto = new UpdateChatRoomRequestDto();
        dto.setDescription(description);
        dto.setCapacity(capacity);
        dto.setIsPrivate(isPrivate);
        dto.setPassword(password);
        return dto;
    }

    private static CreateChatRoomRequestDto createRequest(String name, boolean isPrivate) {
        CreateChatRoomRequestDto dto = new CreateChatRoomRequestDto();
        dto.setName(name);
        dto.setIsPrivate(isPrivate);
        return dto;
    }

    private static ChatRoom room(Long id, String name, boolean isPrivate, String password, boolean isSystem) {
        return ChatRoom.builder().id(id).name(name).roomKey(name).admin("a").loginId("owner").isSystem(isSystem)
                .capacity(50).currentUsers(0).isPrivate(isPrivate).password(password).build();
    }
}
