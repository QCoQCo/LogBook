package com.skull.logbook.controller;

import com.skull.logbook.constant.Role;
import com.skull.logbook.dto.UserResponseDto;
import com.skull.logbook.entity.User;
import com.skull.logbook.service.UserFollowService;
import com.skull.logbook.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final UserFollowService userFollowService;

    /** 화면에 필요한 사용자만 id 또는 loginId로 조회 */
    @GetMapping
    public ResponseEntity<?> getUsers(
            @RequestParam(defaultValue = "") List<Long> ids,
            @RequestParam(defaultValue = "") List<String> loginIds) {
        return ResponseEntity.ok(userService.getPublicUsers(ids, loginIds));
    }

    @GetMapping("/{loginId}")
    public ResponseEntity<?> getUser(@PathVariable String loginId) {
        UserResponseDto user = userService.getBlogOwner(loginId);

        return ResponseEntity.ok(user);
    }

    @PutMapping(value = "/{userId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("#userId == principal.id")
    public ResponseEntity<?> updateProfile(
            @PathVariable Long userId,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestPart(value = "introduction", required = false) String introduction,
            @RequestPart(value = "nickName", required = false) String nickName,
            @RequestPart(value = "layout", required = false) String layout
    ) {
        try {
            User updatedUser = userService.updateUserProfile(userId, file, introduction, nickName, layout);

            return ResponseEntity.ok(Map.of(
                    "message", "프로필이 수정되었습니다.",
                    "profilePhoto", updatedUser.getProfilePhoto() != null ? updatedUser.getProfilePhoto() : "",
                    "introduction", updatedUser.getIntroduction() != null ? updatedUser.getIntroduction() : "",
                    "nickName", updatedUser.getNickName()));

        } catch (IOException e) {
            log.error("프로필 사진 업로드 실패", e);
            return ResponseEntity.internalServerError().body(Map.of("message", "사진 업로드에 실패했습니다."));
        }
    }

    @PatchMapping("/me/role")
    public ResponseEntity<?> updateMyRole(@RequestBody Map<String, String> body) {
        String roleStr = body != null ? body.get("role") : null;
        if (roleStr == null || (!roleStr.equals("USER") && !roleStr.equals("ADMIN"))) {
            return ResponseEntity.badRequest().body(Map.of("message", "role은 USER 또는 ADMIN이어야 합니다."));
        }
        Role role = Role.valueOf(roleStr);
        Map<String, Object> result = userService.updateMyRole(role);
        return ResponseEntity.ok(result);
    }

    /** 현재 로그인 사용자가 대상 유저를 팔로우 중인지 조회 */
    @GetMapping("/{userId}/follow/status")
    public ResponseEntity<?> getFollowStatus(@PathVariable Long userId) {
        boolean following = userFollowService.isFollowing(userId);
        return ResponseEntity.ok(Map.of("following", following));
    }

    /** 대상 유저 팔로우 */
    @PostMapping("/{userId}/follow")
    public ResponseEntity<?> followUser(@PathVariable Long userId) {
        userFollowService.follow(userId);
        return ResponseEntity.ok(Map.of("message", "팔로우했습니다.", "following", true));
    }

    /** 대상 유저 언팔로우 */
    @DeleteMapping("/{userId}/follow")
    public ResponseEntity<?> unfollowUser(@PathVariable Long userId) {
        userFollowService.unfollow(userId);
        return ResponseEntity.ok(Map.of("message", "언팔로우했습니다.", "following", false));
    }
}
