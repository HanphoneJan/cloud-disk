package com.clouddisk.metadata.controller;

import com.clouddisk.common.dto.PageResult;
import com.clouddisk.common.dto.Result;
import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.dto.ShareVerifyRequest;
import com.clouddisk.metadata.entity.ShareLink;
import com.clouddisk.metadata.service.ShareService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequiredArgsConstructor
public class ShareController {

    private final ShareService shareService;

    /**
     * 创建分享链接
     * POST /admin/share
     */
    @PostMapping("/admin/share")
    public Result<Map<String, Object>> createShare(
            @RequestBody ShareCreateRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        ShareLink link = shareService.createShareLink(request, userId);

        Map<String, Object> result = Map.of(
                "token", link.getToken(),
                "expireAt", link.getExpireAt().toString(),
                "maxDownloads", link.getMaxDownloads());
        return Result.success(result);
    }

    /**
     * 验证分享链接
     * POST /share/{token}/verify
     */
    @PostMapping("/share/{token}/verify")
    public Result<Map<String, Object>> verifyShare(
            @PathVariable String token,
            @RequestBody(required = false) ShareVerifyRequest request) {

        String password = request != null ? request.getPassword() : null;
        ShareLink link = shareService.verifyShareToken(token, password);

        Map<String, Object> result = Map.of(
                "token", link.getToken(),
                "objectKeys", link.getObjectKeys(),
                "remaining", link.getMaxDownloads() - link.getCurrentDownloads());
        return Result.success(result);
    }

    /**
     * 我的分享列表
     * GET /admin/shares?pageNum=1&pageSize=20
     */
    @GetMapping("/admin/shares")
    public Result<PageResult<Map<String, Object>>> listMyShares(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {

        com.baomidou.mybatisplus.extension.plugins.pagination.Page<ShareLink> page =
                shareService.listMyShares(userId, pageNum, pageSize);

        List<Map<String, Object>> list = page.getRecords().stream().map(link -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", link.getId());
            m.put("token", link.getToken());
            m.put("objectKeys", link.getObjectKeys());
            m.put("status", link.getStatus() != null ? link.getStatus().name() : null);
            m.put("expireAt", link.getExpireAt() != null ? link.getExpireAt().toString() : null);
            m.put("currentDownloads", link.getCurrentDownloads());
            m.put("maxDownloads", link.getMaxDownloads());
            m.put("createdAt", link.getCreatedAt() != null ? link.getCreatedAt().toString() : null);
            return m;
        }).toList();

        PageResult<Map<String, Object>> result = new PageResult<>(
                list, page.getTotal(), page.getCurrent(), page.getSize());
        return Result.success(result);
    }

    /**
     * 撤销分享
     * POST /admin/share/{id}/revoke
     */
    @PostMapping("/admin/share/{id}/revoke")
    public Result<Void> revokeShare(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        shareService.revokeShare(id, userId);
        return Result.success();
    }

    /**
     * 获取分享文件列表（公开访问）
     * GET /share/{token}/files
     */
    @GetMapping("/share/{token}/files")
    public Result<List<Map<String, Object>>> getShareFiles(@PathVariable String token) {
        return Result.success(shareService.getShareFiles(token));
    }
}
