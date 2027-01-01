package com.skull.logbook;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

// 환경 변수로 지정한 DB에 접속해 스키마와 시드를 만들므로, 빈 MySQL을 띄우는 CI에서만 실행
@EnabledIfEnvironmentVariable(named = "CI", matches = "true")
@SpringBootTest
class LogbookApplicationTests {

	@Test
	void contextLoads() {
	}

}
