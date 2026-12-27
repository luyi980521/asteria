package io.asteria.reconciliation.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MatchRecordDetail {

    /** 左侧记录数量 */
    private Integer leftCount;

    /** 右侧记录数量 */
    private Integer rightCount;

    /** 左侧状态 */
    private String actualLeftStatus;

    /** 右侧状态 */
    private String actualRightStatus;

    /** 重复的源记录 ID(数据重复时使用) */
    private List<Long> duplicateSourceRecordIds;

    /** 左侧币种(币种不一致时使用) */
    private String leftCurrency;

    /** 右侧币种(币种不一致时使用) */
    private String rightCurrency;

    /** 金额差异(金额不匹配时使用) */
    private AmountMismatch amountMismatch;

    /**
     * 存在金额差异时使用
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AmountMismatch {

        /** 金额数量 */
        private String differenceAmount;

        /** 币种 */
        private String differenceCurrency;
    }
}
