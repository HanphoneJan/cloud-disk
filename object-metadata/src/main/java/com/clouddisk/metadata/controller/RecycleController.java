package com.clouddisk.metadata.controller;

import com.clouddisk.common.dto.PageResult;
import com.clouddisk.common.dto.Result;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.service.RecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class RecycleController {

    private final RecycleService recycleService;

    /**
     * 回收站列表
     * GET /admin/recycle?bucketId=&pageNum=1&pageSize=20
     */
    @GetMapping("/admin/recycle")
    public Result<PageResult<Map<String, Object>>> listRecycled(
            @RequestParam(required = false) Long bucketId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {

        com.baomidou.mybatisplus.extension.plugins.pagination.Page<ObjectInfo> page =
                recycleService.listRecycled(bucketId, userId, pageNum, pageSize);

        List<Map<String, Object>> list = page.getRecords().stream().map(obj -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", obj.getId());
            m.put("bucketId", obj.getBucketId());
            m.put("objectKey", obj.getObjectKey());
            m.put("size", obj.getSize());
            m.put("updatedAt", obj.getUpdatedAt() != null ? obj.getUpdatedAt().toString() : null);
            return m;
        }).toList();

        PageResult<Map<String, Object>> result = new PageResult<>(
                list, page.getTotal(), page.getCurrent(), page.getSize());
        return Result.success(result);
    }

    /**
     * 从回收站恢复
     * POST /admin/recycle/{objectId}/restore
     */
    @PostMapping("/admin/recycle/{objectId}/restore")
    public Result<Void> restore(
            @PathVariable Long objectId,
            @RequestParam Long bucketId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        recycleService.restoreObject(objectId, bucketId, userId);
        return Result.success();
    }

    /**
     * 永久删除
     * DELETE /admin/recycle/{objectId}
     */
    @DeleteMapping("/admin/recycle/{objectId}")
    public Result<Void> permanentDelete(
            @PathVariable Long objectId,
            @RequestParam Long bucketId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        recycleService.permanentDelete(objectId, bucketId, userId);
        return Result.success();
    }

    /**
     * 清空回收站
     * DELETE /admin/recycle
     */
    @DeleteMapping("/admin/recycle")
    public Result<Void> emptyRecycle(
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        recycleService.emptyRecycleBin(userId);
        return Result.success();
    }
}
