package com.skull.logbook;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Paths;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;

import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

@EnableJpaAuditing
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
@SpringBootApplication
public class LogbookApplication {

	public static void main(String[] args) {
		loadEnv();
		SpringApplication.run(LogbookApplication.class, args);
	}

	/**
	 * .env 파일을 로드하여 시스템 프로퍼티로 설정.
	 * application.yaml의 ${DB_HOST} 등이 이 값으로 치환됨.
	 */
	private static void loadEnv() {
		String baseDir = System.getProperty("user.dir");
		// spring 모듈에서 실행 시 프로젝트 루트의 .env 사용
		if (baseDir.endsWith("spring")) {
			baseDir = Paths.get(baseDir).getParent().toString();
		}
		Dotenv dotenv = Dotenv.configure()
				.directory(baseDir)
				.ignoreIfMissing()
				.load();

		// 키를 하나씩 적으면 새 설정이 빠지므로 전부 옮김. 소문자 키(db.host)는 DB_HOST로 바꿔서 대응
		for (DotenvEntry entry : dotenv.entries(Dotenv.Filter.DECLARED_IN_ENV_FILE)) {
			setIfAbsent(entry.getKey().replace('.', '_').toUpperCase(), entry.getValue());
		}
	}

	/** 실제 환경 변수나 -D 옵션으로 준 값이 .env보다 우선 */
	private static void setIfAbsent(String key, String value) {
		if (value != null && !value.isBlank() && System.getenv(key) == null && System.getProperty(key) == null) {
			System.setProperty(key, value.trim());
		}
	}
}
