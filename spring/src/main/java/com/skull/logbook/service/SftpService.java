package com.skull.logbook.service;

import com.jcraft.jsch.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.Vector;
import java.util.regex.Pattern;

@Slf4j
@Service
public class SftpService {

    @Value("${file.upload.host}")
    private String host;

    @Value("${file.upload.port}")
    private int port;

    @Value("${file.upload.username}")
    private String username;

    @Value("${file.upload.password}")
    private String password;

    @Value("${file.upload.uploadPath}")
    private String uploadPath;

    /** SFTP 서버 호스트 키 (ssh-keyscan 출력 한 줄). 비어 있으면 서버 신원을 확인하지 않음 */
    @Value("${file.upload.host-key:}")
    private String hostKey;

    private static final int CONNECT_TIMEOUT_MS = 10_000;

    // 경로 조작(../) 방지: 경로 한 칸에 허용되는 문자 (UUID, 파일명.확장자, temp 등)
    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[A-Za-z0-9_-]+(\\.[A-Za-z0-9]+)?$");
    private static final Set<String> ALLOWED_SUB_FOLDERS = Set.of("profile", "blogItems");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".gif", ".webp");

    public static boolean isSafeSegment(String segment) {
        return segment != null && SAFE_SEGMENT.matcher(segment).matches();
    }

    // 잘못된 입력은 서버 오류(500)가 아닌 400으로 응답되도록 IllegalArgumentException 사용
    private static void requireSafeSegment(String segment, String name) {
        if (!isSafeSegment(segment)) {
            throw new IllegalArgumentException("허용되지 않는 경로 값입니다: " + name);
        }
    }

    private static void requireAllowedSubFolder(String subFolder) {
        if (!ALLOWED_SUB_FOLDERS.contains(subFolder)) {
            throw new IllegalArgumentException("허용되지 않는 폴더입니다.");
        }
    }

    @PostConstruct
    void warnWithoutHostKey() {
        if (hostKey.isBlank()) {
            log.warn("SFTP_HOST_KEY가 없어 SFTP 서버의 호스트 키를 검증하지 않습니다.");
        }
    }

    private Session connect() throws JSchException {
        JSch jsch = new JSch();
        if (!hostKey.isBlank()) {
            jsch.setKnownHosts(new ByteArrayInputStream((hostKey.trim() + "\n").getBytes(StandardCharsets.UTF_8)));
        }
        Session session = jsch.getSession(username, host, port);
        session.setPassword(password);
        session.setConfig("StrictHostKeyChecking", hostKey.isBlank() ? "no" : "yes");
        session.connect(CONNECT_TIMEOUT_MS);
        return session;
    }

    /**
     * 사용자별 폴더 경로. 업로드·조회·이동·삭제가 모두 이 경로를 쓴다.
     * uploadPath가 /로 시작하면 절대 경로, 아니면 SFTP 계정의 접속 위치 기준 경로다.
     */
    private String userDir(String subFolder, Long userId) {
        return uploadPath.replace("\\", "/").replaceAll("/+$", "") + "/" + subFolder + "/" + userId;
    }

    /** 없는 상위 폴더부터 차례로 만든다 */
    private static void createDirectories(ChannelSftp channelSftp, String dir) throws SftpException {
        for (int end = dir.indexOf('/', 1); ; end = dir.indexOf('/', end + 1)) {
            String path = end < 0 ? dir : dir.substring(0, end);
            try {
                channelSftp.stat(path);
            } catch (SftpException e) {
                channelSftp.mkdir(path);
            }
            if (end < 0) {
                return;
            }
        }
    }

    public String uploadFile(
            MultipartFile file,
            String subFolder,
            Long userId,
            String... extraPaths
    ) throws IOException {
        Session session = null;
        ChannelSftp channelSftp = null;

        requireAllowedSubFolder(subFolder);
        if (extraPaths != null) {
            for (String path : extraPaths) {
                requireSafeSegment(path, "extraPath");
            }
        }

        String originalFilename = file.getOriginalFilename();
        String extension = "";
        if (originalFilename != null && originalFilename.contains(".")) {
            extension = originalFilename.substring(originalFilename.lastIndexOf(".")).toLowerCase();
        }
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("허용되지 않는 이미지 확장자입니다.");
        }
        String savedFilename = java.util.UUID.randomUUID().toString() + extension;
        // SFTP 서버 상의 저장 경로: uploadPath/{subFolder}/{userId}/{extraPaths}
        String remoteDir = userDir(subFolder, userId);
        if (extraPaths != null && extraPaths.length > 0) {
            remoteDir += "/" + String.join("/", extraPaths);
        }
        String remoteFilePath = remoteDir + "/" + savedFilename;

        try {
            session = connect();
            Channel channel = session.openChannel("sftp");
            channel.connect();
            channelSftp = (ChannelSftp) channel;

            createDirectories(channelSftp, remoteDir);

            // 파일 업로드
            try (InputStream inputStream = file.getInputStream()) {
                channelSftp.put(inputStream, remoteFilePath);
            }

            log.info("SFTP Upload Success: {}", remoteFilePath);

            // TODO: 실제 웹에서 접근 가능한 URL은 다를 수 있음.
            // 현재는 업로드 성공에 집중하고, 저장된 경로 정보를 반환
            // 프록시나 웹 서버 설정에 따라 URL 매핑 필요
            // 예: https://{host}/images/profile/{userId}/{filename}
            // 임시로 DB에는 파일명만 저장하거나, 규칙에 따른 URL을 저장해야 함.
            // 프론트엔드/백엔드 Context Path(/api) 일치를 위해 /api 추가
            if (extraPaths != null && extraPaths.length > 0) {
                return "/api/img/"
                        + subFolder + "/"
                        + userId + "/"
                        + String.join("/", extraPaths)
                        + "/"
                        + savedFilename;
            } else {
                return "/api/img/"
                        + subFolder + "/"
                        + userId + "/"
                        + savedFilename;
            }

        } catch (JSchException | SftpException e) {
            log.error("SFTP Upload Failure", e);
            throw new IOException("SFTP Upload Failure: " + e.getMessage());
        } finally {
            if (channelSftp != null) {
                channelSftp.disconnect();
            }
            if (session != null) {
                session.disconnect();
            }
        }
    }

    public void deleteImages(List<String> files, Long userId, String sessionId) {
        Session session = null;
        ChannelSftp channelSftp = null;

        try {
            session = connect();
            channelSftp = (ChannelSftp) session.openChannel("sftp");
            channelSftp.connect();

            // 1. 파일 삭제
            for (String fileUrl : files) {
                // 1-1. "/api/img" 제거
                String relativePath = fileUrl.replaceFirst("^/api/img", "");
                relativePath = relativePath.replace("\\", "/"); // 윈도우 경로 대응

                // 1-2. 경로를 분해하여 서버에서 userId 검증 후 재조합
                // 예시 경로: /blogItems/{userId}/... (temp/final 모두 대응)
                String[] parts = relativePath.split("/");
                if (parts.length < 4 || !parts[0].isEmpty() || !"blogItems".equals(parts[1])) { // /blogItems/userId/filename
                    log.warn("잘못된 파일 경로: {}", relativePath);
                    continue;
                }
                boolean unsafe = false;
                for (int i = 3; i < parts.length; i++) {
                    if (!isSafeSegment(parts[i])) {
                        unsafe = true;
                        break;
                    }
                }
                if (unsafe) {
                    log.warn("경로 조작 의심 요청 차단: {}", relativePath);
                    continue;
                }

                // server-side userId 검증
                String pathUserIdStr = parts[2]; // 2번째 인덱스가 항상 userId
                try {
                    Long pathUserId = Long.parseLong(pathUserIdStr);
                    if (!pathUserId.equals(userId)) {
                        log.warn("사용자 ID 위조 가능성 발견: {} vs {}", pathUserId, userId);
                        continue; // 삭제하지 않음
                    }
                } catch (NumberFormatException e) {
                    log.warn("경로 내 userId가 숫자가 아님: {}", pathUserIdStr);
                    continue;
                }

                // 안전하게 server-side userId로 재조합
                String fullPath = userDir("blogItems", userId) + "/"
                        + String.join("/", Arrays.copyOfRange(parts, 3, parts.length));

                try {
                    channelSftp.lstat(fullPath);
                    channelSftp.rm(fullPath);
                    log.info("파일 삭제 성공: {}", fullPath);
                } catch (SftpException ignored) {
                    log.warn("삭제할 파일이 존재하지 않음: {}", fullPath);
                }
            }

            // 2. temp/sessionId 폴더 삭제
            if (!isSafeSegment(sessionId)) {
                log.warn("잘못된 sessionId, temp 폴더 삭제 생략: {}", sessionId);
                return;
            }
            String tempFolder = userDir("blogItems", userId) + "/temp/" + sessionId;

            try {
                Vector<ChannelSftp.LsEntry> remainingFiles = channelSftp.ls(tempFolder);
                for (ChannelSftp.LsEntry entry : remainingFiles) {
                    String name = entry.getFilename();
                    if (!name.equals(".") && !name.equals("..")) {
                        channelSftp.rm(tempFolder + "/" + name);
                    }
                }
                channelSftp.rmdir(tempFolder);
                log.info("Temp 세션 폴더 삭제 완료: {}", tempFolder);
            } catch (SftpException e) {
                log.warn("Temp 세션 폴더가 존재하지 않거나 삭제 실패: {}", tempFolder);
            }

        } catch (Exception e) {
            log.error("deleteImages 중 오류 (무시됨)", e); // throw 하지 않음
        } finally {
            if (channelSftp != null) channelSftp.disconnect();
            if (session != null) session.disconnect();
        }
    }

    public byte[] downloadFileWithPath(
            String subFolder,
            Long userId,
            String relativePath
    ) throws IOException {
        Session session = null;
        ChannelSftp channelSftp = null;
        byte[] fileContent = null;

        requireAllowedSubFolder(subFolder);
        for (String segment : relativePath.split("/")) {
            requireSafeSegment(segment, "filename");
        }

        // 경로: uploadPath/{subFolder}/{userId}/{filename}
        String targetFullPath = userDir(subFolder, userId) + "/" + relativePath;

        try {
            session = connect();
            Channel channel = session.openChannel("sftp");
            channel.connect();
            channelSftp = (ChannelSftp) channel;

            try (InputStream inputStream = channelSftp.get(targetFullPath)) {
                fileContent = inputStream.readAllBytes();
            }

        } catch (JSchException | SftpException e) {
            log.error("SFTP Download Failure: " + targetFullPath, e);
            throw new IOException("파일 다운로드 실패: " + e.getMessage());
        } finally {
            if (channelSftp != null) {
                channelSftp.disconnect();
            }
            if (session != null) {
                session.disconnect();
            }
        }
        return fileContent;
    }

    public void moveTempSessionFiles(
            String subFolder,
            Long userId,
            String editId,
            List<String> files
    ) throws IOException {

        Session session = null;
        ChannelSftp channelSftp = null;

        requireAllowedSubFolder(subFolder);
        requireSafeSegment(editId, "editId");
        if (files != null) {
            for (String filename : files) {
                requireSafeSegment(filename, "filename");
            }
        }

        try {
            String finalDir = userDir(subFolder, userId);
            String tempSessionPath = finalDir + "/temp/" + editId;

            session = connect();
            channelSftp = (ChannelSftp) session.openChannel("sftp");
            channelSftp.connect();

            log.info("==== MOVE TEMP SESSION START ====");
            log.info("tempSessionPath: {}", tempSessionPath);
            log.info("finalDir: {}", finalDir);
            log.info("files: {}", files);

            // tempSession 존재 확인 (cd 쓰지 않음)
            try {
                channelSftp.lstat(tempSessionPath);
            } catch (SftpException e) {
                log.warn("Temp session folder not found: {}", tempSessionPath);
                return;
            }

            for (String filename : files) {

                String from = tempSessionPath + "/" + filename;
                String to = finalDir + "/" + filename;

                try {
                    log.info("FROM: {}", from);
                    log.info("TO: {}", to);

                    // 파일 존재 확인
                    channelSftp.lstat(from);

                    // 동일 파일 존재 시 삭제 (충돌 방지)
                    try {
                        channelSftp.lstat(to);
                        channelSftp.rm(to);
                        log.info("Existing file removed: {}", to);
                    } catch (SftpException ignored) {
                        // 존재하지 않으면 무시
                    }

                    channelSftp.rename(from, to);

                    log.info("파일 이동 성공: {}", filename);

                } catch (SftpException e) {
                    log.error("파일 이동 실패: {}", filename, e);
                    throw new IOException("파일 이동 실패: " + filename, e);
                }
            }

            // ===============================
            // temp 폴더 정리
            // ===============================

            Vector<ChannelSftp.LsEntry> remainingFiles = channelSftp.ls(tempSessionPath);

            for (ChannelSftp.LsEntry entry : remainingFiles) {
                String name = entry.getFilename();
                if (!name.equals(".") && !name.equals("..")) {
                    channelSftp.rm(tempSessionPath + "/" + name);
                }
            }

            channelSftp.rmdir(tempSessionPath);

            log.info("Temp session moved and cleaned: {}", editId);
            log.info("==== MOVE TEMP SESSION END ====");

        } catch (Exception e) {
            log.error("Temp 세션 이동 실패", e);
            throw new IOException("Temp 세션 이동 실패", e);
        } finally {
            if (channelSftp != null) channelSftp.disconnect();
            if (session != null) session.disconnect();
        }
    }
}
