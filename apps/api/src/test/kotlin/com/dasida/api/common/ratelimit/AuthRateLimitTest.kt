package com.dasida.api.common.ratelimit

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.net.URI
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = [
        "app.rate-limit.store=memory",
        "app.rate-limit.auth.login.limit=2",
        "app.rate-limit.auth.signup.limit=2",
        "app.rate-limit.auth.login.window-seconds=60",
        "app.rate-limit.auth.signup.window-seconds=60",
    ],
)
class AuthRateLimitTest(
    @param:Autowired private val mvc: MockMvc,
) {
    @Test
    fun `로그인은 IP당 limit 초과 시 429를 반환한다`() {
        val body = """{"email":"missing@dasida.com","password":"wrong-password"}"""
        repeat(2) {
            mvc.post("/api/auth/login") {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect { status { isUnauthorized() } }
        }
        mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isTooManyRequests() }
            header { exists("Retry-After") }
        }
    }

    @Test
    fun `회원가입은 IP당 limit 초과 시 429를 반환한다`() {
        repeat(2) {
            val email = "rate-limit-${UUID.randomUUID()}@dasida.com"
            val body = """{"email":"$email","password":"password1!","name":"한도"}"""
            mvc.post("/api/auth/signup") {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect { status { isCreated() } }
        }
        val body = """{"email":"rate-limit-${UUID.randomUUID()}@dasida.com","password":"password1!","name":"한도"}"""
        mvc.post("/api/auth/signup") {
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isTooManyRequests() }
            header { exists("Retry-After") }
        }
    }

    @Test
    fun `로그인 경로를 퍼센트 인코딩해도 IP당 limit 이 적용된다`() {
        // 회귀 가드: 규칙을 requestURI 원문으로 비교하면 %6Cogin 이 로그인으로 라우팅되면서 한도만 피해 간다.
        fun login(i: Int) = mvc.post(URI.create("/api/auth/%6Cogin")) {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"encoded-$i@dasida.com","password":"wrong-password"}"""
            header("X-Forwarded-For", "198.51.100.21")
        }
        repeat(2) { login(it).andExpect { status { isUnauthorized() } } }
        login(2).andExpect { status { isTooManyRequests() } }
    }

    @Test
    fun `X-Forwarded-For 앞쪽 값을 바꿔도 로그인 limit 을 피할 수 없다`() {
        // 회귀 가드: Nginx 의 $proxy_add_x_forwarded_for 는 실제 IP 를 뒤에 붙인다. 첫 값을 믿으면 매번 새 IP 로 보인다.
        fun login(i: Int) = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"spoof-$i@dasida.com","password":"wrong-password"}"""
            header("X-Forwarded-For", "192.0.2.$i, 198.51.100.22")
        }
        repeat(2) { login(it).andExpect { status { isUnauthorized() } } }
        login(2).andExpect { status { isTooManyRequests() } }
    }
}

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = ["app.rate-limit.enabled=false"])
class AuthRateLimitDisabledTest(
    @param:Autowired private val mvc: MockMvc,
) {
    @Test
    fun `rate limit 비활성화 시 로그인 요청이 429로 차단되지 않는다`() {
        val body = """{"email":"missing@dasida.com","password":"wrong-password"}"""
        repeat(5) {
            mvc.post("/api/auth/login") {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect { status { isUnauthorized() } }
        }
    }
}
