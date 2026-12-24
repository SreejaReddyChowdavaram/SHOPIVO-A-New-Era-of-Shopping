package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;

/**
 * Isolated client contract for calling the Python Fraud ML Inference Service.
 * Must NEVER be wired into checkout or used to block customer transactions.
 */
public interface FraudMlInferenceClient {

    MlInferenceResponse predict(FraudFeatures features, String orderReference);

    boolean isCircuitOpen();
}
