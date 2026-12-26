package com.towinly.report.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.auth.security.JwtUtil;
import com.towinly.report.entity.Report;
import com.towinly.report.repository.ReportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class ReportServiceDbTest {

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository users;
    @Autowired ReportRepository reports;
    @Autowired org.springframework.jdbc.core.JdbcTemplate sql;

    @Test
    void theFourthOpenReportAboutOnePersonIsRefusedWithTheReason() throws Exception {
        User reporter = member();
        User reported = member();
        for (int i = 0; i < 3; i++) report(reporter, reported).andExpect(status().isOk());

        report(reporter, reported).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(ReportService.ALREADY_REPORTED));
        report(member(), reported).andExpect(status().isOk());

        reports.deleteById(filedBy(reporter).get(0).getId());
        report(reporter, reported).andExpect(status().isOk());
    }

    @Test
    void theTwentyFirstReportOfTheDayIsRefusedAndTheTwentiethIsNot() throws Exception {
        User reporter = member();
        IntStream.range(0, 19).forEach(i -> reports.save(Report.builder()
                .reporter(reporter).reportedUser(member()).reason("Rude").build()));

        report(reporter, member()).andExpect(status().isOk());

        report(reporter, member()).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(ReportService.TOO_MANY_TODAY));

        sql.update("update reports set created_at = ? where id = ?",
                LocalDateTime.now().minusDays(2), filedBy(reporter).get(0).getId());
        report(reporter, member()).andExpect(status().isOk());
    }

    @Test
    void tappingReportManyTimesAtOnceStillStopsAtThree() throws Exception {
        User reporter = member();
        User reported = member();

        List<Thread> taps = IntStream.range(0, 8).mapToObj(i -> new Thread(() -> {
            try {
                report(reporter, reported);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        })).toList();
        taps.forEach(Thread::start);
        for (Thread tap : taps) tap.join();

        assertThat(filedBy(reporter)).hasSize(3);
    }

    private List<Report> filedBy(User reporter) {
        return reports.findAllWithUsers().stream()
                .filter(r -> r.getReporter().getId().equals(reporter.getId())).toList();
    }

    private ResultActions report(User reporter, User reported) throws Exception {
        String token = jwtUtil.generateToken(reporter.getId().toString(), reporter.getEmail(), "ELDER", 0, true);
        return mvc.perform(post("/api/reports").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reportedUserId\":\"" + reported.getId() + "\",\"reason\":\"Rude\"}"));
    }

    private User member() {
        String name = "rp" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(UserRole.ELDER).emailVerified(true).build());
    }
}
