package com.yunus.service;

import com.yunus.dto.common.PageResponse;
import com.yunus.dto.order.OrderItemRequest;
import com.yunus.dto.order.OrderRequest;
import com.yunus.dto.order.OrderResponse;
import com.yunus.entity.Order;
import com.yunus.entity.OrderItem;
import com.yunus.entity.Product;
import com.yunus.entity.User;
import com.yunus.enums.OrderStatus;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.mapper.OrderMapper;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.OrderRepository;
import com.yunus.repository.UserRepository;
import com.yunus.util.PageableValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final Set<String> ORDER_SORT_FIELDS = Set.of("id", "status", "totalPrice", "createdAt");

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final UserRepository userRepository;
    private final ProductService productService;
    private final IdempotencyService idempotencyService;

    @Override
    @Transactional
    public OrderResponse createOrder(OrderRequest request, UserPrincipal principal, String idempotencyKey) {
        Optional<Long> oncekiSiparis = idempotencyService.claim(principal.getId(), idempotencyKey, request);
        if (oncekiSiparis.isPresent()) {
            return orderMapper.toResponse(findOrderOrThrow(oncekiSiparis.get()));
        }

        OrderResponse response = createOrder(request, principal);
        idempotencyService.complete(principal.getId(), idempotencyKey, response.getId());
        return response;
    }


    @Override
    @Transactional
    public OrderResponse createOrder(OrderRequest request, UserPrincipal principal) {
        User user = userRepository.findById(principal.getId())
                .orElseThrow(() -> new BusinessException(
                        ErrorType.NOT_FOUND, "Kullanıcı bulunamadı"));

        Order order = Order.builder()
                .user(user)
                .status(OrderStatus.PENDING)
                .build();

        BigDecimal total = BigDecimal.ZERO;

        // Herkes ürünleri aynı sırayla (id'ye göre) kilitlesin: ters sıralı iki sipariş deadlock oluşturmasın
        List<OrderItemRequest> siraliKalemler = request.getItems().stream()
                .sorted(Comparator.comparing(OrderItemRequest::getProductId))
                .toList();

        for (OrderItemRequest itemRequest : siraliKalemler) {


            Product product = productService.decreaseStockAndGetProduct(
                    itemRequest.getProductId(),
                    itemRequest.getQuantity()
            );

            OrderItem orderItem = OrderItem.builder()
                    .order(order)
                    .product(product)
                    .quantity(itemRequest.getQuantity())
                    .unitPrice(product.getPrice())
                    .build();


            order.getOrderItems().add(orderItem);

            total = total.add(orderItem.getUnitPrice().multiply(BigDecimal.valueOf(itemRequest.getQuantity())));
        }

        order.setTotalPrice(total);

        Order savedOrder = orderRepository.save(order);

        return orderMapper.toResponse(savedOrder);
    }

    @Override
    @Transactional
    public void markAsPaid(Long orderId) {
        changeStatus(findOrderOrThrow(orderId), OrderStatus.PAID);
    }

    @Override
    @Transactional
    public OrderResponse cancelOrder(Long orderId, UserPrincipal principal) {
        Order order = getOrderEntityForOwner(orderId, principal);
        cancelAndRestoreStock(order);
        return orderMapper.toResponse(order);
    }

    @Override
    @Transactional
    public boolean cancelExpiredOrder(Long orderId) {
        Order order = findOrderOrThrow(orderId);
        if (order.getStatus() != OrderStatus.PENDING) {
            return false;   // listelendikten sonra ödenmiş ya da iptal edilmiş: dokunma
        }
        cancelAndRestoreStock(order);
        return true;
    }

    private void cancelAndRestoreStock(Order order) {
        changeStatus(order, OrderStatus.CANCELLED);
        for (OrderItem item : order.getOrderItems()) {
            productService.increaseStock(item.getProduct().getId(), item.getQuantity());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long id, UserPrincipal principal) {
        Order order = findOrderOrThrow(id);
        assertCanAccess(order, principal);
        return orderMapper.toResponse(order);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> getOrdersByUser(Long userId, Pageable pageable) {
        PageableValidator.validateSort(pageable, ORDER_SORT_FIELDS);
        return PageResponse.from(orderRepository.findByUserId(userId, pageable).map(orderMapper::toResponse));
    }


    @Override
    @Transactional
    public OrderResponse updateOrderStatus(Long orderId, OrderStatus newStatus) {

        if (newStatus != OrderStatus.SHIPPED && newStatus != OrderStatus.DELIVERED) {
            throw new BusinessException(ErrorType.VALIDATION_ERROR,
                    "Yönetici yalnızca SHIPPED veya DELIVERED durumlarına geçebilir.");
        }
        Order order = findOrderOrThrow(orderId);
        changeStatus(order, newStatus);
        return orderMapper.toResponse(order);
    }

    @Override
    @Transactional(readOnly = true)
    public Order getOrderEntityForOwner(Long id, UserPrincipal principal) {
        Order order = findOrderOrThrow(id);
        if (!order.getUser().getId().equals(principal.getId())) {
            throw orderNotFound(id);
        }
        return order;
    }

    @Override
    @Transactional(readOnly = true)
    public Order getOrderEntityForAccess(Long id, UserPrincipal principal) {
        Order order = findOrderOrThrow(id);
        assertCanAccess(order, principal);
        return order;
    }


    @Override
    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> getAllOrders(Pageable pageable) {
        PageableValidator.validateSort(pageable, ORDER_SORT_FIELDS);
        return PageResponse.from(orderRepository.findAll(pageable).map(orderMapper::toResponse));
    }

    private BusinessException orderNotFound(Long id) {
        return new BusinessException(ErrorType.NOT_FOUND, "Sipariş bulunamadı, id: " + id);
    }

    private Order findOrderOrThrow(Long id) {
        return orderRepository.findById(id).orElseThrow(() -> orderNotFound(id));
    }

    private void assertCanAccess(Order order, UserPrincipal principal) {
        boolean isOwner = order.getUser().getId().equals(principal.getId());
        if (!isOwner && !principal.isAdmin()) {
            throw orderNotFound(order.getId());
        }

    }

    private void changeStatus(Order order, OrderStatus target) {
        if (!order.getStatus().canTransitionTo(target)) {
            throw new BusinessException(ErrorType.INVALID_STATUS_TRANSITION,
                    order.getStatus() + " durumundan " + target + " durumuna geçiş yapılamaz.");
        }
        order.setStatus(target);
    }


}