package com.skull.logbook.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 채팅방 메타정보. 시드/사용자 생성 모두 MySQL 관리. 메시지는 Firebase.
@Entity
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "chatRoom")
public class ChatRoom extends BaseUpdatedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 화면에 보이는 이름. 바뀔 수 있으므로 저장 위치를 정하는 데 쓰지 않는다. */
    @Column(nullable = false)
    private String name;

    /** Firestore 저장 위치를 정하는 고정 키. 한 번 정해지면 바꾸지 않는다. */
    @Column
    private String roomKey;

    @Column(nullable = false)
    private String admin;

    /** 생성자 loginId. 삭제 권한 체크용. */
    @Column(nullable = false)
    private String loginId;

    // 시드 방 여부. true면 삭제 불가.
    @Column(nullable = false)
    private Boolean isSystem;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private Integer capacity;

    /** 실제 접속자는 Firestore presence에 있어 사용하지 않음. DB 열이 NOT NULL이라 0으로만 저장한다. */
    @Column(nullable = false)
    private Integer currentUsers;

    @Column(nullable = false)
    private Boolean isPrivate;

    @Column
    private String password;

    /** 키가 생기기 전에 만든 방은 이름으로 저장 위치를 정했으므로 그 이름이 키가 된다. */
    @PostLoad
    void fillRoomKey() {
        if (roomKey == null) {
            roomKey = name;
        }
    }

    public void updateSettings(String name, String description, Integer capacity, Boolean isPrivate, String password) {
        this.name = name;
        this.description = description;
        this.capacity = capacity;
        this.isPrivate = isPrivate;
        this.password = password;
    }
}
