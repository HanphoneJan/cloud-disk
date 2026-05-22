package com.clouddisk.metadata.service;

import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.entity.ShareLink;

import java.util.List;
import java.util.Map;

public interface ShareService {

    ShareLink createShareLink(ShareCreateRequest request, Long userId);

    ShareLink verifyShareToken(String token, String password);

    List<ShareLink> listMyShares(Long userId);

    void revokeShare(Long shareId, Long userId);

    List<Map<String, Object>> getShareFiles(String token);
}
