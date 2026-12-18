package com.example.coupontracker.llm.gemma;

import android.os.ParcelFileDescriptor;
import com.example.coupontracker.llm.gemma.IGemmaVisionCallback;

interface IGemmaVisionService {
    int getProcessId();
    void prepare(long requestId, String stage, String requestKind, int contextCapacityTokens, IGemmaVisionCallback callback);
    void validateModel(long requestId, String stagedModelPath, int contextCapacityTokens, IGemmaVisionCallback callback);
    void inferText(long requestId, String filename, String format, String prompt, IGemmaVisionCallback callback);
    void infer(
        long requestId,
        in ParcelFileDescriptor image,
        String prompt,
        String stage,
        String requestKind,
        int contextCapacityTokens,
        int maxOutputTokens,
        IGemmaVisionCallback callback
    );
    void inferLiteRt(
        long requestId,
        String filename,
        in ParcelFileDescriptor image,
        String prompt,
        String reply,
        int maxOutputTokens,
        IGemmaVisionCallback callback
    );
    void releaseLiteRt(long requestId, String filename, IGemmaVisionCallback callback);
}
