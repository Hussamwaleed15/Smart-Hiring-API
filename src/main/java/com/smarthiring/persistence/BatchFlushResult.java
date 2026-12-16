package com.smarthiring.persistence;

public record BatchFlushResult(int applicationsWritten, int changesWritten) {
}
