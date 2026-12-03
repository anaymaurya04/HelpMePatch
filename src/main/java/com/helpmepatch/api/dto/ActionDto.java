package com.helpmepatch.api.dto;

import java.util.List;

public record ActionDto(String name, String riskTier, boolean compensable,
                        List<ParamSpecDto> params) {
}
