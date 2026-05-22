package com.clouddisk.storage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.storage.entity.OutboxMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OutboxMessageMapper extends BaseMapper<OutboxMessage> {
}
