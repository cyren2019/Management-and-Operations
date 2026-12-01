package com.company.ops.scope;

public class ScopeAccessDeniedException extends RuntimeException {
    public ScopeAccessDeniedException(String message) {
        super(message);
    }
}
