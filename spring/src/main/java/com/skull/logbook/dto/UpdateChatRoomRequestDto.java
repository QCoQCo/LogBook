package com.skull.logbook.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 채팅방 수정 요청. null인 항목은 바꾸지 않는다. */
@Getter
@Setter
@NoArgsConstructor
public class UpdateChatRoomRequestDto {

    private String name;
    private String description;
    private Integer capacity;
    private Boolean isPrivate;
    /** 비어 있으면 기존 비밀번호 유지 */
    private String password;
}
