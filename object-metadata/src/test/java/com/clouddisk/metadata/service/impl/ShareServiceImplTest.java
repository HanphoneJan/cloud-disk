package com.clouddisk.metadata.service.impl;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ShareLink;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.mapper.ShareLinkMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("ShareServiceImpl — 创建分享归属校验")
class ShareServiceImplTest {

    private ShareLinkMapper shareLinkMapper;
    private BucketInfoMapper bucketInfoMapper;
    private ShareServiceImpl service;

    @BeforeEach
    void setUp() {
        shareLinkMapper = mock(ShareLinkMapper.class);
        bucketInfoMapper = mock(BucketInfoMapper.class);
        service = new ShareServiceImpl(shareLinkMapper, bucketInfoMapper,
                mock(ObjectInfoMapper.class), new ObjectMapper());
    }

    private ShareCreateRequest request() {
        ShareCreateRequest req = new ShareCreateRequest();
        req.setBucketName("victim");
        req.setObjectKeys(List.of("/a.txt"));
        return req;
    }

    @Test
    @DisplayName("非 owner 不能为别人的 Bucket 创建分享")
    void createRejectsNonOwner() {
        BucketInfo bucket = new BucketInfo();
        bucket.setId(1L);
        bucket.setBucketName("victim");
        bucket.setOwnerUserId(100L);
        bucket.setStatus(BucketInfo.Status.ACTIVE);
        when(bucketInfoMapper.selectOne(any())).thenReturn(bucket);

        BaseException ex = assertThrows(BaseException.class,
                () -> service.createShareLink(request(), 200L));

        assertEquals(S3ErrorCode.ACCESS_DENIED, ex.getErrorCode());
        verify(shareLinkMapper, never()).insert(any(ShareLink.class));
    }

    @Test
    @DisplayName("owner 可以创建分享")
    void createAllowsOwner() {
        BucketInfo bucket = new BucketInfo();
        bucket.setId(1L);
        bucket.setBucketName("victim");
        bucket.setOwnerUserId(100L);
        bucket.setStatus(BucketInfo.Status.ACTIVE);
        when(bucketInfoMapper.selectOne(any())).thenReturn(bucket);

        ShareLink link = service.createShareLink(request(), 100L);

        assertNotNull(link.getToken());
        verify(shareLinkMapper).insert(any(ShareLink.class));
    }
}
