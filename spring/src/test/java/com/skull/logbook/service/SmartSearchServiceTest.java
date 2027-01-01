package com.skull.logbook.service;

import tools.jackson.databind.ObjectMapper;
import com.skull.logbook.dto.SearchResponseDto;
import com.skull.logbook.entity.Post;
import com.skull.logbook.repository.CommonCodeRepository;
import com.skull.logbook.repository.PostRepository;
import com.skull.logbook.repository.PostTagRepository;
import com.skull.logbook.repository.SearchMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SmartSearchServiceTest {

    private static final Long USER_ID = 1L;

    private final PostRepository postRepository = mock(PostRepository.class);
    private final PostService postService = mock(PostService.class);
    private final List<ClientRequest> aiRequests = new ArrayList<>();
    private ClientResponse aiResponse;
    private SmartSearchService service;
    private List<Long> returnedIds;

    @BeforeEach
    void setUp() {
        WebClient webClient = WebClient.builder().exchangeFunction(request -> {
            aiRequests.add(request);
            return Mono.just(aiResponse);
        }).build();
        service = new SmartSearchService(postRepository, mock(PostTagRepository.class), postService,
                mock(CommonCodeRepository.class), mock(SearchMetadataRepository.class), webClient,
                new ObjectMapper(), "secret-key", List.of("model-a"));
        when(postService.toPostResponseDtoList(anyList(), any())).thenAnswer(call -> {
            List<Post> posts = call.getArgument(0);
            returnedIds = posts.stream().map(Post::getId).toList();
            return new ArrayList<>();
        });
    }

    @Test
    void anonymousSearchDoesNotCallAi() {
        SearchResponseDto result = service.search("자바", 0, 20, false, false, null);

        assertEquals(0, aiRequests.size());
        assertEquals("EMPTY_RESULT", result.getSearchSource());
    }

    @Test
    void sendsApiKeyInHeaderAndAcceptsIntegerWeights() {
        aiResponse = ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE).body("""
                {"candidates":[{"content":{"parts":[{"text":
                "{\\"translatedQuery\\":\\"java\\",\\"synonyms\\":null,\\"suggestedTags\\":[\\"Java\\"],\\"relatedTopics\\":[],\\"semanticWeightMap\\":{\\"Java\\":1}}"
                }]}}]}""").build();
        List<Post> posts = posts(1);
        when(postRepository.searchByKeyword(eq("java"), anyBoolean(), any())).thenReturn(posts);

        service.search("자바", 0, 20, false, false, USER_ID);

        assertEquals(List.of(1L), returnedIds);
        assertFalse(aiRequests.get(0).url().toString().contains("secret-key"));
        assertEquals("secret-key", aiRequests.get(0).headers().getFirst("x-goog-api-key"));
    }

    @Test
    void pausesAiCallsAfterFailure() {
        aiResponse = ClientResponse.create(HttpStatus.NOT_FOUND).build();

        service.search("자바", 0, 20, false, false, USER_ID);
        service.search("파이썬", 0, 20, false, false, USER_ID);

        assertEquals(1, aiRequests.size());
    }

    @Test
    void pagesHaveNoDuplicatesOrGaps() {
        List<Post> posts = posts(45);
        when(postRepository.searchByKeyword(any(), anyBoolean(), any())).thenReturn(posts);

        List<Long> all = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            service.search("java", page, 20, false, false, null);
            all.addAll(returnedIds);
        }

        assertEquals(45, all.size());
        assertEquals(45, all.stream().distinct().count());
    }

    private static List<Post> posts(int count) {
        List<Post> posts = new ArrayList<>();
        for (long id = 1; id <= count; id++) {
            Post post = Post.builder().id(id).userId(1L).title("java 글 " + id).content("본문").isActive(true).build();
            ReflectionTestUtils.setField(post, "createdAt", LocalDateTime.of(2026, 1, 1, 0, 0));
            posts.add(post);
        }
        return posts;
    }
}
