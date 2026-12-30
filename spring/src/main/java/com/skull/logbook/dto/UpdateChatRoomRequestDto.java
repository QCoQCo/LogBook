package com.skull.logbook.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 채팅방 수정 요청. null인 항목은 바꾸지 않는다. 이름은 메시지 저장 위치를 정하므로 수정할 수 없다. */
@Getter
@Setter
@NoArgsConstructor
public class UpdateChatRoomRequestDto {

    private String description;
    private Integer capacity;
    private Boolean isPrivate;
    /** 비어 있으면 기존 비밀번호 유지 */
    private String password;
}
