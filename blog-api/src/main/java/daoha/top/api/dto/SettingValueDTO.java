package daoha.top.api.dto;

/** 修改配置时提交原生 JSON 值，例如 page_size 的数字 10。 */
public record SettingValueDTO(Object value) {}
