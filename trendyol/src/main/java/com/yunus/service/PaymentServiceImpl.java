package com.yunus.service;

import com.yunus.dto.payment.PaymentRequest;
import com.yunus.dto.payment.PaymentResponse;
import com.yunus.entity.Order;
import com.yunus.entity.Payment;
import com.yunus.enums.OrderStatus;
import com.yunus.enums.PaymentStatus;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.mapper.PaymentMapper;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {
    private static final String ORDER_ID_UNIQUE_CONSTRAINT = "payments_order_id_key";

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final OrderService orderService;

    @Override
    @Transactional
    public PaymentResponse createPayment(PaymentRequest paymentRequest, UserPrincipal principal) {

        Order order = orderService.getOrderEntityForOwner(paymentRequest.getOrderId(), principal);

        paymentRepository.findByOrderId(paymentRequest.getOrderId()).ifPresent(payment -> {
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY, "Bu siparişe ait ödeme zaten var, orderId: " + order.getId());
        });


        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessException(ErrorType.INVALID_PAYMENT, "Sipariş durumu oluşturulmuş olmalıdır.");
        }


        if (order.getTotalPrice().compareTo(paymentRequest.getAmount()) != 0) {
            throw new BusinessException(
                    ErrorType.INVALID_PAYMENT, "Beklenen: " + order.getTotalPrice() + ", gelen: " + paymentRequest.getAmount()
            );
        }
        Payment payment = Payment.builder()
                .order(order)
                .amount(paymentRequest.getAmount())
                .method(paymentRequest.getMethod())
                .status(PaymentStatus.SUCCESS)
                .paidAt(LocalDateTime.now())
                .build();


        Payment savedPayment;

        try {
            savedPayment = paymentRepository.save(payment);
        } catch (DataIntegrityViolationException e) {
            if (!isOrderIdUniqueViolation(e)) {
                throw e;
            }
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY,
                    "Bu siparişe ait ödeme zaten var, orderId: " + order.getId());
        }

        orderService.markAsPaid(order.getId());

        return paymentMapper.toResponse(savedPayment);
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentResponse getPaymentByOrderId(Long orderId, UserPrincipal principal) {
        orderService.getOrderEntityForAccess(orderId, principal);
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new BusinessException(ErrorType.NOT_FOUND, "Ödeme kaydı bulunamadı, orderId: " + orderId));

        return paymentMapper.toResponse(payment);
    }

    private static boolean isOrderIdUniqueViolation(DataIntegrityViolationException e) {
        for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && ORDER_ID_UNIQUE_CONSTRAINT.equalsIgnoreCase(cve.getConstraintName())) {
                return true;
            }
        }
        String mesaj = e.getMostSpecificCause().getMessage();
        return mesaj != null && mesaj.contains(ORDER_ID_UNIQUE_CONSTRAINT);
    }
}
