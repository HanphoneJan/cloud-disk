package com.clouddisk.metadata.controller;

import com.clouddisk.common.dto.Result;
import com.clouddisk.metadata.dto.AccessKeyCreated;
import com.clouddisk.metadata.entity.AccessKeyInfo;
import com.clouddisk.metadata.service.AccessKeyService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Access Key 管理。走 JWT（网关的 /api/** 路由），只能操作自己的密钥。
 *
 * <p>机器客户端拿这里的 AK/SK 去签 SigV4，浏览器不需要它。
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/access-keys")
public class AccessKeyController {

    private final AccessKeyService accessKeyService;

    @GetMapping
    public Result<List<Map<String, Object>>> list(
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        List<AccessKeyInfo> keys = accessKeyService.list(userId);
        List<Map<String, Object>> view = keys.stream().map(AccessKeyController::toView).toList();
        return Result.success(view);
    }

    @PostMapping
    public ResponseEntity<Result<AccessKeyCreated>> create(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestBody(required = false) CreateRequest request) {

        String description = request == null ? null : request.getDescription();
        AccessKeyCreated created = accessKeyService.create(userId, description);
        return ResponseEntity.status(201).body(Result.success(created));
    }

    @DeleteMapping("/{accessKey}")
    public Result<Void> revoke(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @PathVariable String accessKey) {

        accessKeyService.revoke(userId, accessKey);
        return Result.success();
    }

    private static Map<String, Object> toView(AccessKeyInfo info) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("accessKey", info.getAccessKey());
        view.put("description", info.getDescription());
        view.put("status", info.getStatus());
        view.put("createdAt", info.getCreatedAt());
        view.put("revokedAt", info.getRevokedAt());
        return view;
    }

    @Data
    public static class CreateRequest {
        private String description;
    }
}
