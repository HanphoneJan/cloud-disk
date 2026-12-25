package com.clouddisk.common.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 批量删除结果：逐 key 区分成功与失败。
 *
 * <p>失败仅表示后端明确报告了该 key 的错误；整批不可用时仍由后端抛异常，
 * 调用方不应把空 errors 理解为一定成功。
 */
public class DeleteResult {

    private final List<String> deleted = new ArrayList<>();
    private final Map<String, String> errors = new LinkedHashMap<>();

    public List<String> getDeleted() {
        return deleted;
    }

    public Map<String, String> getErrors() {
        return errors;
    }

    public void addDeleted(String key) {
        deleted.add(key);
    }

    public void addError(String key, String message) {
        errors.put(key, message);
    }

    public static DeleteResult success(List<String> keys) {
        DeleteResult result = new DeleteResult();
        for (String key : keys) {
            result.addDeleted(key);
        }
        return result;
    }
}
