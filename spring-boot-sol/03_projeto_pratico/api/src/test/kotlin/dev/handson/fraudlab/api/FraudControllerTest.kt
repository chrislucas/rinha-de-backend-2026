package dev.handson.fraudlab.api

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.get
import kotlin.test.Test

@WebMvcTest(FraudController::class)
class FraudControllerTest(@param:Autowired val mvc: MockMvc) {

  @Test
  fun readyAnswers200() {
    mvc.get("/ready").andExpect { status { isOk() } }
  }

  @Test
  fun fraudScoreIsAPlaceholderThatPointsToStep4() {
    mvc.post("/fraud-score") {
      contentType = MediaType.APPLICATION_JSON
      content = "{}"
    }.andExpect {
      status { isNotImplemented() }
      content { contentType(MediaType.APPLICATION_PROBLEM_JSON) }
      jsonPath("$.passo") { value(4) }
    }
  }
}
