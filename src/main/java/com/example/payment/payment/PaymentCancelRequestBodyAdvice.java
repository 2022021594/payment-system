package com.example.payment.payment;

import java.lang.reflect.Type;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * 취소 본문이 JSON {@code null}처럼 있는데 객체가 아니면 400으로 거절한다.
 * <p>
 * 본문이 아예 없으면 전액 취소지만, {@code null}을 읽은 결과도 똑같이 {@code null}이라 컨트롤러에서는 둘을 구분할 수 없다.
 * Spring은 본문이 있을 때만 {@link #afterBodyRead}를 부르므로 여기서 구분한다. 본문이 없으면 이 메서드를 거치지 않는다.
 */
@ControllerAdvice
class PaymentCancelRequestBodyAdvice extends RequestBodyAdviceAdapter {

	@Override
	public boolean supports(MethodParameter methodParameter, Type targetType,
			Class<? extends HttpMessageConverter<?>> converterType) {
		return methodParameter.getParameterType() == PaymentCancelRequest.class;
	}

	@Override
	public Object afterBodyRead(Object body, HttpInputMessage inputMessage, MethodParameter parameter,
			Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
		if (body == null) {
			throw new HttpMessageNotReadableException(
					"취소 본문은 {\"amount\": n} 형식이어야 합니다. 전액 취소는 본문 없이 요청하세요.", inputMessage);
		}
		return body;
	}

}
