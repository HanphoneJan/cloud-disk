package com.clouddisk.metadata.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.entity.ShareLink;

import java.util.List;
import java.util.Map;

public interface ShareService {

    ShareLink createShareLink(ShareCreateRequest request, Long userId);

    ShareLink verifyShareToken(String token, String password);

    Page<ShareLink> listMyShares(Long userId, int pageNum, int pageSize);

    void revokeShare(Long shareId, Long userId);

    List<Map<String, Object>> getShareFiles(String token);
}
