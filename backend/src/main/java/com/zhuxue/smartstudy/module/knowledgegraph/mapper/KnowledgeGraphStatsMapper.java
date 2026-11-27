package com.zhuxue.smartstudy.module.knowledgegraph.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 知识图解班级错题统计（V2.11 M5 第二步）。
 * 口径：该班已批改（GRADED）提交中未得满分（含教师复核分覆盖）的作答，
 * 按题目关联知识点聚合，作为"班级高频错题"数据来源。
 */
@Mapper
public interface KnowledgeGraphStatsMapper {

    /**
     * 统计班级高频错题知识点（按答错次数倒序）。
     */
    @Select("""
            SELECT qk.knowledge_id AS knowledgeId, COUNT(*) AS wrongCount
            FROM answer_record ar
            JOIN submission s ON s.id = ar.submission_id
            JOIN assignment a ON a.id = s.assignment_id
            JOIN assignment_question aq ON aq.assignment_id = s.assignment_id AND aq.question_id = ar.question_id
            JOIN question_knowledge qk ON qk.question_id = ar.question_id
            WHERE a.class_id = #{classId}
              AND s.status = 'GRADED'
              AND ar.grade_status = 'GRADED'
              AND COALESCE(ar.reviewed_score, ar.score) IS NOT NULL
              AND COALESCE(ar.reviewed_score, ar.score) < aq.score
            GROUP BY qk.knowledge_id
            ORDER BY wrongCount DESC, knowledgeId ASC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectHotKnowledge(@Param("classId") Long classId, @Param("limit") int limit);

    /**
     * 选取班级指定知识点下的答错作答 ID（记录任务来源高频错题，最多 40 条）。
     */
    @Select("""
            <script>
            SELECT DISTINCT ar.id
            FROM answer_record ar
            JOIN submission s ON s.id = ar.submission_id
            JOIN assignment a ON a.id = s.assignment_id
            JOIN assignment_question aq ON aq.assignment_id = s.assignment_id AND aq.question_id = ar.question_id
            JOIN question_knowledge qk ON qk.question_id = ar.question_id
            WHERE a.class_id = #{classId}
              AND s.status = 'GRADED'
              AND ar.grade_status = 'GRADED'
              AND COALESCE(ar.reviewed_score, ar.score) IS NOT NULL
              AND COALESCE(ar.reviewed_score, ar.score) &lt; aq.score
              AND qk.knowledge_id IN
              <foreach collection="knowledgeIds" item="kid" open="(" separator="," close=")">#{kid}</foreach>
            ORDER BY ar.id
            LIMIT 40
            </script>
            """)
    List<Long> selectWrongAnswerIds(@Param("classId") Long classId, @Param("knowledgeIds") List<Long> knowledgeIds);
}
