package com.helpmepatch.engine;

public class UndoNotPossibleException extends RuntimeException {
    public UndoNotPossibleException(String reason) {
        super(reason);
    }
}
