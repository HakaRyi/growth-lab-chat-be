package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.go.go.chat.config.ChatGifProperties;
import com.go.go.chat.dto.ChatGifPageResponse;
import com.go.go.chat.service.ChatGifServiceImpl;
import com.go.go.common.ErrorCode;
import com.go.go.exception.ExternalServiceException;
import com.go.go.exception.FieldValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ChatGifServiceUnitTest {

    private ChatGifProperties chatGifProperties;
    private MockRestServiceServer mockGiphyServer;
    private ChatGifServiceImpl chatGifService;

    @BeforeEach
    void setUp() {
        chatGifProperties = new ChatGifProperties();
        chatGifProperties.setApiKey("test-giphy-key");
        chatGifProperties.setBaseUrl("https://api.giphy.com/v1/gifs");
        chatGifProperties.setRating("pg");
        chatGifProperties.setDefaultLimit(24);
        chatGifProperties.setMaxLimit(50);
        chatGifProperties.setCacheTtlSeconds(120);

        RestClient.Builder restClientBuilder = RestClient.builder().baseUrl(chatGifProperties.getBaseUrl());
        mockGiphyServer = MockRestServiceServer.bindTo(restClientBuilder).build();
        chatGifService = new ChatGifServiceImpl(chatGifProperties);
        ReflectionTestUtils.setField(chatGifService, "giphyRestClient", restClientBuilder.build());
    }

    @Test
    void getTrending_withoutConfiguredApiKey_throwsServiceUnavailable() {
        chatGifProperties.setApiKey("   ");

        assertThatThrownBy(() -> chatGifService.getTrending(null, null))
                .isInstanceOf(ExternalServiceException.class)
                .satisfies(throwable -> {
                    ExternalServiceException serviceEx = (ExternalServiceException) throwable;
                    assertThat(serviceEx.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(serviceEx.getErrorCode()).isEqualTo(ErrorCode.GIF_NOT_CONFIGURED);
                });
    }

    @Test
    void getTrending_parsesResponseAndServesFromCacheOnRepeatCall() {
        String giphyPayload = """
                {
                  "data": [
                    {
                      "id": "abc123",
                      "title": "Happy Cat",
                      "images": {
                        "fixed_width": {
                          "url": "https://media.giphy.com/media/abc123/200w.gif",
                          "width": "200",
                          "height": "150"
                        },
                        "fixed_width_small": {
                          "url": "https://media.giphy.com/media/abc123/100w.gif",
                          "width": "100",
                          "height": "75"
                        }
                      }
                    }
                  ],
                  "pagination": {
                    "total_count": 48,
                    "count": 1,
                    "offset": 0
                  }
                }
                """;

        mockGiphyServer
                .expect(once(), requestTo(containsString("https://api.giphy.com/v1/gifs/trending")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("api_key", "test-giphy-key"))
                .andExpect(queryParam("limit", "24"))
                .andExpect(queryParam("offset", "0"))
                .andExpect(queryParam("rating", "pg"))
                .andRespond(withSuccess(giphyPayload, MediaType.APPLICATION_JSON));

        ChatGifPageResponse firstPage = chatGifService.getTrending(null, null);
        ChatGifPageResponse secondPage = chatGifService.getTrending(24, 0);

        mockGiphyServer.verify();
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.items().get(0).gifId()).isEqualTo("abc123");
        assertThat(firstPage.items().get(0).title()).isEqualTo("Happy Cat");
        assertThat(firstPage.items().get(0).url()).isEqualTo("https://media.giphy.com/media/abc123/200w.gif");
        assertThat(firstPage.items().get(0).previewUrl()).isEqualTo("https://media.giphy.com/media/abc123/100w.gif");
        assertThat(firstPage.items().get(0).width()).isEqualTo(200);
        assertThat(firstPage.items().get(0).height()).isEqualTo(150);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(secondPage).isEqualTo(firstPage);
    }

    @Test
    void search_clampsLimitAndComputesHasMoreFalseAtEndOfResults() {
        String giphyPayload = """
                {
                  "data": [
                    {
                      "id": "xyz789",
                      "title": "Thumbs Up",
                      "images": {
                        "downsized": {
                          "url": "https://media2.giphy.com/media/xyz789/giphy.gif",
                          "width": "320",
                          "height": "240"
                        }
                      }
                    }
                  ],
                  "pagination": {
                    "total_count": 11,
                    "count": 1,
                    "offset": 10
                  }
                }
                """;

        mockGiphyServer
                .expect(once(), requestTo(containsString("https://api.giphy.com/v1/gifs/search")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("q", "thumbs%20up"))
                .andExpect(queryParam("limit", "50"))
                .andExpect(queryParam("offset", "10"))
                .andRespond(withSuccess(giphyPayload, MediaType.APPLICATION_JSON));

        ChatGifPageResponse gifPage = chatGifService.search("  thumbs up  ", 200, 10);

        mockGiphyServer.verify();
        assertThat(gifPage.limit()).isEqualTo(50);
        assertThat(gifPage.offset()).isEqualTo(10);
        assertThat(gifPage.hasMore()).isFalse();
        assertThat(gifPage.items().get(0).previewUrl()).isEqualTo("https://media2.giphy.com/media/xyz789/giphy.gif");
    }

    @Test
    void search_withBlankQuery_throwsFieldValidationException() {
        assertThatThrownBy(() -> chatGifService.search("   ", 24, 0))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(throwable -> {
                    FieldValidationException validationEx = (FieldValidationException) throwable;
                    assertThat(validationEx.getDetails()).containsKey("q");
                });
    }

    @Test
    void getTrending_whenGiphyReturnsServerError_throwsBadGateway() {
        mockGiphyServer
                .expect(once(), requestTo(containsString("https://api.giphy.com/v1/gifs/trending")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> chatGifService.getTrending(24, 0))
                .isInstanceOf(ExternalServiceException.class)
                .satisfies(throwable -> {
                    ExternalServiceException serviceEx = (ExternalServiceException) throwable;
                    assertThat(serviceEx.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(serviceEx.getErrorCode()).isEqualTo(ErrorCode.GIF_PROVIDER_ERROR);
                });
    }
}
