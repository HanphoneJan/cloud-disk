package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.constant.BusinessConstants;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BucketNotFoundException;
import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.entity.ShareLink;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.mapper.ShareLinkMapper;
import com.clouddisk.metadata.service.ShareService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ShareServiceImpl implements ShareService {

    private final ShareLinkMapper shareLinkMapper;
    private final BucketInfoMapper bucketInfoMapper;
    private final ObjectInfoMapper objectInfoMapper;
    private final ObjectMapper objectMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public ShareLink createShareLink(ShareCreateRequest request, Long userId) {
        // 查找 Bucket
        BucketInfo bucket = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, request.getBucketName()));
        if (bucket == null || bucket.getStatus() != BucketInfo.Status.ACTIVE) {
            throw new BucketNotFoundException(request.getBucketName());
        }
        if (userId == null || !userId.equals(bucket.getOwnerUserId())) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Access Denied.");
        }

        // 生成短码（8 字节随机 → Base64URL）
        byte[] tokenBytes = new byte[8];
        secureRandom.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        ShareLink link = new ShareLink();
        link.setToken(token);
        link.setBucketId(bucket.getId());
        link.setUserId(bucket.getOwnerUserId());

        try {
            link.setObjectKeys(objectMapper.writeValueAsString(request.getObjectKeys()));
        } catch (JsonProcessingException e) {
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "序列化失败");
        }

        // 密码 bcrypt
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            link.setPassword(passwordEncoder.encode(request.getPassword()));
        }

        // 有效期
        long expireMinutes = request.getExpireMinutes() != null ? request.getExpireMinutes() : BusinessConstants.DEFAULT_SHARE_EXPIRE_MINUTES;
        link.setExpireAt(LocalDateTime.now().plusMinutes(expireMinutes));

        link.setMaxDownloads(request.getMaxDownloads() != null ? request.getMaxDownloads() : 0);
        link.setCurrentDownloads(0);
        link.setStatus(ShareLink.Status.ACTIVE);

        shareLinkMapper.insert(link);

        log.info("分享链接已创建: token={}, objects={}, expireAt={}", token, request.getObjectKeys(), link.getExpireAt());
        return link;
    }

    @Override
    public ShareLink verifyShareToken(String token, String password) {
        ShareLink link = shareLinkMapper.selectOne(
                new LambdaQueryWrapper<ShareLink>()
                        .eq(ShareLink::getToken, token));

        if (link == null) {
            throw new BaseException(S3ErrorCode.NO_SUCH_KEY, "分享链接不存在");
        }

        // 检查状态
        if (link.getStatus() != ShareLink.Status.ACTIVE) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "分享链接已过期或已被撤销");
        }

        // 检查过期
        if (LocalDateTime.now().isAfter(link.getExpireAt())) {
            link.setStatus(ShareLink.Status.EXPIRED);
            shareLinkMapper.updateById(link);
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "分享链接已过期");
        }

        // 密码校验
        if (link.getPassword() != null) {
            if (password == null || password.isBlank()) {
                throw new BaseException(S3ErrorCode.ACCESS_DENIED, "需要密码访问");
            }
            if (!passwordEncoder.matches(password, link.getPassword())) {
                throw new BaseException(S3ErrorCode.ACCESS_DENIED, "密码错误");
            }
        }

        // 原子增加下载计数并校验上限
        int updated = shareLinkMapper.incrementDownloadCount(link.getId());
        if (updated == 0) {
            // 已达上限，标记过期
            link.setStatus(ShareLink.Status.EXPIRED);
            shareLinkMapper.updateById(link);
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "下载次数已用完");
        }

        // 刷新当前计数（用于返回）
        link.setCurrentDownloads(link.getCurrentDownloads() + 1);

        return link;
    }

    @Override
    public com.baomidou.mybatisplus.extension.plugins.pagination.Page<ShareLink> listMyShares(Long userId, int pageNum, int pageSize) {
        if (userId == null) {
            com.baomidou.mybatisplus.extension.plugins.pagination.Page<ShareLink> emptyPage =
                    new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize);
            emptyPage.setRecords(List.of());
            emptyPage.setTotal(0);
            return emptyPage;
        }
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<ShareLink> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize);
        return shareLinkMapper.findByOwnerUserIdPage(userId, page);
    }

    @Override
    public void revokeShare(Long shareId, Long userId) {
        ShareLink link = shareLinkMapper.selectById(shareId);
        if (link == null) {
            throw new BaseException(S3ErrorCode.NO_SUCH_KEY, "分享链接不存在");
        }
        // 验证所有权：分享所属 bucket 的 owner 必须匹配
        BucketInfo bucket = bucketInfoMapper.selectById(link.getBucketId());
        if (bucket == null || !bucket.getOwnerUserId().equals(userId)) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "无权撤销此分享链接");
        }
        link.setStatus(ShareLink.Status.REVOKED);
        shareLinkMapper.updateById(link);
        log.info("分享链接已撤销: id={}, token={}", shareId, link.getToken());
    }

    @Override
    public List<Map<String, Object>> getShareFiles(String token) {
        ShareLink link = shareLinkMapper.selectOne(
                new LambdaQueryWrapper<ShareLink>()
                        .eq(ShareLink::getToken, token));

        if (link == null) {
            throw new BaseException(S3ErrorCode.NO_SUCH_KEY, "分享链接不存在");
        }
        if (link.getStatus() != ShareLink.Status.ACTIVE) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "分享链接已过期或已被撤销");
        }
        if (LocalDateTime.now().isAfter(link.getExpireAt())) {
            link.setStatus(ShareLink.Status.EXPIRED);
            shareLinkMapper.updateById(link);
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "分享链接已过期");
        }

        // 解析 objectKeys JSON
        List<String> objectKeys;
        try {
            objectKeys = objectMapper.readValue(link.getObjectKeys(), new TypeReference<List<String>>() {});
        } catch (JsonProcessingException e) {
            log.error("解析分享对象列表失败: token={}", token, e);
            return List.of();
        }

        // 查询文件元数据
        List<ObjectInfo> objects = objectInfoMapper.selectList(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getBucketId, link.getBucketId())
                        .in(ObjectInfo::getObjectKey, objectKeys)
                        .eq(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL));

        List<Map<String, Object>> result = new ArrayList<>();
        for (ObjectInfo obj : objects) {
            Map<String, Object> item = new HashMap<>();
            item.put("objectKey", obj.getObjectKey());
            item.put("size", obj.getSize());
            item.put("contentType", obj.getContentType());
            item.put("etag", obj.getEtag());
            result.add(item);
        }
        return result;
    }
}
