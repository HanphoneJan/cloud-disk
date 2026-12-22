package com.clouddisk.metadata.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clouddisk.metadata.entity.ObjectInfo;

public interface RecycleService {

    Page<ObjectInfo> listRecycled(Long bucketId, Long userId, int pageNum, int pageSize);

    void restoreObject(Long objectId, Long bucketId, Long userId);

    void cleanExpiredObjects();

    void permanentDelete(Long objectId, Long bucketId, Long userId);

    void emptyRecycleBin(Long userId);
}
