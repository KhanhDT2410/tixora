package com.tixora.backend;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.tixora.backend.dto.response.EventDetailResponse;
import com.tixora.backend.service.EventService;
import com.tixora.backend.service.PublicEventCache;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.*;

class PublicEventCacheTests {
    @Test
    void commitDuringCacheMissPreventsOldFill() {
        var events = mock(EventService.class);
        var redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
        var cache = new PublicEventCache(events, redis, JsonMapper.builder().build(), 30);
        var values = redis.opsForValue();
        when(values.get(anyString())).thenReturn(null);
        when(events.detail(1L)).thenAnswer(call -> {
            cache.invalidate(new PublicEventCache.EventChanged(1L));
            return mock(EventDetailResponse.class);
        });
        cache.detail(1L);
        verify(values, only()).get(anyString());
    }
}
