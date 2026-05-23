package com.clouddisk.metadata.service;

import com.clouddisk.metadata.entity.ObjectInfo;

import java.util.List;

public interface RecycleService {

    List<ObjectInfo> listRecycled(Long bucketId, Long userId);

    void restoreObject(Long objectId, Long bucketId);

    void cleanExpiredObjects();

    void permanentDelete(Long objectId, Long bucketId, Long userId);

    void emptyRecycleBin(Long userId);
}
