package com.aftersales.care;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 在一个 Spring Boot 进程中运行售后工作台和后台定时任务。 */
@SpringBootApplication
@EnableScheduling
public class CareApplication {
    /** 启动售后工作台。网页、业务接口和定时任务随同一个应用启动。 */
    public static void main(String[] args) {
        SpringApplication.run(CareApplication.class, args);
    }
}
