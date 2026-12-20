package io.asteria.job;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 后台任务独立入口。仅扫描任务包、业务服务及其依赖，隔离其他应用的执行入口。
 */
@EnableScheduling
@MapperScan(annotationClass = Mapper.class, basePackages = {
        "io.asteria.balance.infrastructure.persistence.mapper",
        "io.asteria.currency.infrastructure.persistence.mapper",
        "io.asteria.ledger.infrastructure.persistence.mapper",
        "io.asteria.payment.infrastructure.persistence.mapper",
        "io.asteria.settlement.infrastructure.persistence.mapper",
        "io.asteria.reconciliation.infrastructure.persistence.mapper"
})
@SpringBootApplication(scanBasePackages = {
        "io.asteria.job",
        "io.asteria.infrastructure",
        "io.asteria.balance.application.service",
        "io.asteria.balance.application.assembler",
        "io.asteria.balance.infrastructure.persistence",
        "io.asteria.currency.application.service",
        "io.asteria.currency.infrastructure.persistence",
        "io.asteria.ledger.application.service",
        "io.asteria.ledger.application.assembler",
        "io.asteria.ledger.application.resolver",
        "io.asteria.ledger.infrastructure.persistence",
        "io.asteria.payment.application.service",
        "io.asteria.payment.application.assembler",
        "io.asteria.payment.application.port.router",
        "io.asteria.payment.infrastructure.channel",
        "io.asteria.payment.infrastructure.config",
        "io.asteria.payment.infrastructure.persistence",
        "io.asteria.settlement.application.service",
        "io.asteria.settlement.application.assembler",
        "io.asteria.settlement.application.port.router",
        "io.asteria.settlement.infrastructure.persistence",
        "io.asteria.reconciliation.application.service",
        "io.asteria.reconciliation.application.parser",
        "io.asteria.reconciliation.infrastructure.config",
        "io.asteria.reconciliation.infrastructure.file",
        "io.asteria.reconciliation.infrastructure.persistence"
})
public class AsteriaJobApplication {

    /**
     * 启动后台调度上下文。
     *
     * @param args Spring Boot 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(AsteriaJobApplication.class, args);
    }
}
