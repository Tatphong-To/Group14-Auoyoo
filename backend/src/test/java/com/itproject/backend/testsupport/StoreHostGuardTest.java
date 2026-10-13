package com.itproject.backend.testsupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ตัวกันเชื่อมต่อเว็บร้านค้าทำงานจริง — ถูกบล็อกตั้งแต่ขั้นแปลงชื่อโดเมน ไม่มี request ออกไปถึงร้าน */
class StoreHostGuardTest {

    @AfterEach
    void forgetIntentionalAttempts() {
        // เทสต์นี้ตั้งใจลองเชื่อมต่อเอง -> ล้างบันทึกก่อน StoreHostGuardExtension จะตรวจ
        StoreHostBlockingResolverProvider.drainAttempts();
    }

    @Test
    void storeHosts_areBlockedAtDnsLookup_andRecorded() {
        // JDK ห่อ exception ใหม่ (ข้อความเหลือแค่ชื่อโดเมน) — ใช้รายการที่ resolver จดไว้ยืนยันว่าถูกตัวกันของเราบล็อก
        assertThatThrownBy(() -> InetAddress.getByName("www.jib.co.th")).isInstanceOf(UnknownHostException.class);
        assertThatThrownBy(() -> InetAddress.getByName("img.advice.co.th")).isInstanceOf(UnknownHostException.class);
        assertThatThrownBy(() -> InetAddress.getByName("media-cdn.bnn.in.th")).isInstanceOf(UnknownHostException.class);

        assertThat(StoreHostBlockingResolverProvider.drainAttempts())
                .containsExactly("www.jib.co.th", "img.advice.co.th", "media-cdn.bnn.in.th");
    }

    @Test
    void httpClientCallToAStore_failsBeforeAnyRequestLeaves() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://www.bnn.in.th/")).build();

        assertThatThrownBy(() -> client.send(request, HttpResponse.BodyHandlers.discarding()))
                .isInstanceOf(java.net.ConnectException.class);
        assertThat(StoreHostBlockingResolverProvider.drainAttempts()).contains("www.bnn.in.th");
    }

    @Test
    void otherHostsStillResolve() throws Exception {
        assertThat(InetAddress.getByName("localhost")).isNotNull();
        assertThat(StoreHostBlockingResolverProvider.isStoreHost("notjib.co.th.example.com")).isFalse();
    }
}
