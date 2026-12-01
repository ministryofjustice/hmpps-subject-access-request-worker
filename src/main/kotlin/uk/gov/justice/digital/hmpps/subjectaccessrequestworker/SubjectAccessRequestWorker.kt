package uk.gov.justice.digital.hmpps.subjectaccessrequestworker

import net.javacrumbs.shedlock.core.LockProvider
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import javax.sql.DataSource

@SpringBootApplication
@EnableScheduling
@EnableAsync
@ConfigurationPropertiesScan
class SubjectAccessRequestWorker {
  @Bean
  fun lockProvider(dataSource: DataSource): LockProvider = JdbcTemplateLockProvider(dataSource)
}

fun main(args: Array<String>) {
  runApplication<SubjectAccessRequestWorker>(*args)
}
