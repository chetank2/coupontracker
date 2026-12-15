package com.example.coupontracker.llm.gemma;

oneway interface IGemmaVisionCallback {
    void onCompleted(long requestId, String response);
    void onFailed(long requestId, String errorType, String message);
}
