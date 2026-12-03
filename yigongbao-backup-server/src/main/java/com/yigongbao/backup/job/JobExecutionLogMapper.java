package com.yigongbao.backup.job;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

/** 任务执行日志持久化接口；使用 MyBatis-Plus，禁止 XML SQL。 */
@Mapper
public interface JobExecutionLogMapper extends BaseMapper<JobExecutionLogEntity> {
    /** Only read the identifier fields; large manifest JSON documents stay in the database. */
    @Select("""
            SELECT source_order_id,
                   COALESCE(snapshot_real, NULLIF(snapshot_code, visible), business_real, snapshot_code, job_code) AS `real`,
                   visible
            FROM (
                SELECT j.source_order_id, NULLIF(j.order_code, '') AS job_code, NULLIF(s.order_code, '') AS snapshot_code,
                       NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(s.order_raw_json),s.order_raw_json,'{}'), '$.orderCode')), 'null'), '') AS snapshot_real,
                       COALESCE(NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(j.order_business_json),j.order_business_json,'{}'), '$.orderNo')), 'null'), ''),
                                NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(j.order_business_json),j.order_business_json,'{}'), '$.orderCode')), 'null'), '')) AS business_real,
                       COALESCE(NULLIF(s.public_order_code, ''),
                                NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(s.display_json),s.display_json,'{}'), '$.publicOrderCode')), 'null'), ''),
                                NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(s.order_raw_json),s.order_raw_json,'{}'), '$.publicOrderCode')), 'null'), ''),
                                NULLIF(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(j.order_business_json),j.order_business_json,'{}'), '$.publicOrderCode')), 'null'), '')) AS visible
                  FROM bk_job_order j
                  LEFT JOIN bk_order_snapshot s ON s.id = j.snapshot_id AND s.source_order_id = j.source_order_id AND s.is_deleted = 0
                 WHERE j.job_id = #{jobId} AND j.is_deleted = 0
            ) job_order_codes
            """)
    List<JobOrderDisplay> displayOrders(@Param("jobId") long jobId);
}
