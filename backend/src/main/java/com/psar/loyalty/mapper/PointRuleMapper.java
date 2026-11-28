package com.psar.loyalty.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.loyalty.dto.response.PointRuleResponse;
import com.psar.loyalty.entity.PointRule;
import org.mapstruct.Mapper;

@Mapper(config = CentralMapperConfig.class)
public interface PointRuleMapper {

    PointRuleResponse toResponse(PointRule rule);
}
