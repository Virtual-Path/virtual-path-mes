package com.mes.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.common.entity.SysApiToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface SysApiTokenMapper extends BaseMapper<SysApiToken> {

    @Select("SELECT * FROM sys_api_token WHERE token_hash = #{tokenHash} AND deleted = 0 LIMIT 1")
    SysApiToken selectByTokenHash(@Param("tokenHash") String tokenHash);

    @Update("UPDATE sys_api_token SET last_used_at = #{lastUsedAt} WHERE id = #{id}")
    int updateLastUsedAt(@Param("id") Long id, @Param("lastUsedAt") LocalDateTime lastUsedAt);
}
