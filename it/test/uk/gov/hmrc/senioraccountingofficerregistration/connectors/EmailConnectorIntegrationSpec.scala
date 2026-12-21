/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.senioraccountingofficerregistration.connectors

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.*
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.{IntegrationPatience, ScalaFutures}
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import org.scalatestplus.play.guice.GuiceOneAppPerSuite
import play.api.inject.bind
import org.mockito.Mockito.mock
import uk.gov.hmrc.senioraccountingofficerregistration.services.registration.{RegistrationService, RegistrationWorker}
import play.api.Application
import play.api.http.{HeaderNames, MimeTypes, Status}
import play.api.inject.guice.GuiceApplicationBuilder
import uk.gov.hmrc.http.HeaderCarrier
import uk.gov.hmrc.mongo.play.PlayMongoModule
import uk.gov.hmrc.senioraccountingofficerregistration.models.{EmailRequest, EmailTemplate}

import java.util.UUID

class EmailConnectorIntegrationSpec
    extends AnyWordSpec
    with Matchers
    with ScalaFutures
    with IntegrationPatience
    with GuiceOneAppPerSuite
    with BeforeAndAfterAll {

  private val wireMockServer = WireMockServer(options().dynamicPort())

  override def fakeApplication(): Application = {
    wireMockServer.start()

    GuiceApplicationBuilder()
      .configure("work-items.enabled" -> false)
      .configure(
        "microservice.services.email.protocol" -> "http",
        "microservice.services.email.host"     -> "localhost",
        "microservice.services.email.port"     -> wireMockServer.port()
      )
      .overrides(
        bind[RegistrationService].toInstance(mock(classOf[RegistrationService])),
        bind[RegistrationWorker].toInstance(mock(classOf[RegistrationWorker]))
      )
      .disable[PlayMongoModule]
      .build()
  }

  override def afterAll(): Unit = {
    wireMockServer.stop()
    super.afterAll()
  }

  private val correlationId   = UUID.randomUUID().toString
  private given HeaderCarrier = HeaderCarrier(extraHeaders = Seq("correlationId" -> correlationId))
  private lazy val connector  = app.injector.instanceOf[EmailConnector]

  "postEmail" should {
    "post the email request to the HMRC email endpoint" in {
      val request = EmailRequest(
        to = Seq("contact1@example.com"),
        templateId = EmailTemplate.RegistrationConfirmationEnglish.templateId,
        parameters = Map(
          "recipientName" -> "contact 1"
        )
      )
      val expectedRequestBody =
        """{
          |  "to": ["contact1@example.com"],
          |  "templateId": "dsao_registration_confirmation",
          |  "parameters": {
          |    "recipientName": "contact 1"
          |  }
          |}""".stripMargin

      wireMockServer.stubFor(
        post(urlEqualTo("/hmrc/email"))
          .withHeader(HeaderNames.CONTENT_TYPE, containing(MimeTypes.JSON))
          .withHeader("CorrelationId", equalTo(correlationId))
          .withRequestBody(equalToJson(expectedRequestBody))
          .willReturn(aResponse().withStatus(Status.ACCEPTED))
      )

      connector.postEmail(request).futureValue.status shouldBe Status.ACCEPTED
    }

    "return the raw response without throwing on a non-202 status" in {
      val request =
        EmailRequest(
          to = Seq("contact1@example.com"),
          templateId = EmailTemplate.RegistrationConfirmationEnglish.templateId,
          parameters = Map.empty
        )

      wireMockServer.stubFor(
        post(urlEqualTo("/hmrc/email"))
          .willReturn(aResponse().withStatus(Status.BAD_REQUEST).withBody("bad request"))
      )

      val result = connector.postEmail(request).futureValue
      result.status shouldBe Status.BAD_REQUEST
      result.body shouldBe "bad request"
    }
  }
}
