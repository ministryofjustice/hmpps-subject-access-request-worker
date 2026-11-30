package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.integration

import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService

@Import(S3TestUtils::class, NoSchedulingConfig::class)
class DocumentStoreServicePurgeCacheIntTest(
  @Autowired private val documentStoreService: DocumentStoreService,
  @Autowired private val s3TestUtil: S3TestUtils,
) : IntegrationTestBase() {

  @AfterEach
  fun cleanup() {
    s3TestUtil.clearBucket()
  }

  @Test
  fun `purgeCache deletes all objects for the request and leaves other requests untouched`(): Unit = runBlocking {
    val sar = SubjectAccessRequest()
    val otherSar = SubjectAccessRequest()

    val sarKeys = listOf(
      "${sar.id}/service-a.html",
      "${sar.id}/service-b.html",
      "${sar.id}/service-a/attachments/file.txt",
    )
    val otherKey = "${otherSar.id}/service-a.html"

    sarKeys.forEach { s3TestUtil.putFile(S3TestUtils.S3File(it, "content")) }
    s3TestUtil.putFile(S3TestUtils.S3File(otherKey, "content"))

    assertThat(documentStoreService.purgeCache(sar)).isEqualTo(3)

    sarKeys.forEach { assertThat(s3TestUtil.documentExists(it)).isFalse() }
    assertThat(s3TestUtil.documentExists(otherKey)).isTrue()
  }

  @Test
  fun `purgeCache deletes more objects than a single list page returns`(): Unit = runBlocking {
    val sar = SubjectAccessRequest()
    val keys = (1..1005).map { "${sar.id}/attachments/$it.txt" }
    keys.forEach { s3TestUtil.putFile(S3TestUtils.S3File(it, "x")) }

    assertThat(documentStoreService.purgeCache(sar)).isEqualTo(1005)

    assertThat(s3TestUtil.documentExists(keys.first())).isFalse()
    assertThat(s3TestUtil.documentExists(keys.last())).isFalse()
  }

  @Test
  fun `purgeCache is a no-op when nothing is cached`(): Unit = runBlocking {
    assertThat(documentStoreService.purgeCache(SubjectAccessRequest())).isZero()
  }
}
