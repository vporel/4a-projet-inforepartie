package com.inforepartie.projet;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pages d'erreur affichées par Spring Boot (/error) : on simule ce que fait Tomcat après une erreur
 * (attribut ERROR_STATUS_CODE), et on vérifie la page choisie : error/413, error/4xx ou error/5xx.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ErrorPagesTest {

    @Autowired
    private MockMvc mvc;

    @ParameterizedTest
    @CsvSource({
            "413, File too large", // photo de plus de 12 Mo refusée par Tomcat
            "400, Bad request",        // ex. /photos/abc/image
            "405, Bad request",        // ex. GET sur une URL réservée au POST
            "500, Internal error"
    })
    void errorShowsAFriendlyPageWithoutTechnicalDetails(int code, String title) throws Exception {
        mvc.perform(get("/error").with(user("alice"))
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, code)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/photos")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().is(code))
                .andExpect(content().string(containsString(title)))
                .andExpect(content().string(not(containsString("Whitelabel"))));
    }
}
