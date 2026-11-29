package com.psar.order.service.orders;

import com.psar.order.dto.response.DriverResponse;
import com.psar.order.entity.OrderStatus;
import com.psar.order.repository.OrderRepository;
import com.psar.user.dto.response.DriverSummary;
import com.psar.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The drivers staff pick from when assigning a CITY order (users list is ADMIN only). */
@Service
@RequiredArgsConstructor
public class DriverService {

    private final UserDirectoryService userDirectoryService;
    private final OrderRepository orderRepository;

    /** Every active driver (a short list, not paginated), by name, with their OUT_FOR_DELIVERY count. */
    @Transactional(readOnly = true)
    public List<DriverResponse> list() {
        List<DriverSummary> drivers = userDirectoryService.drivers();
        if (drivers.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> out = orderRepository.countByDriverInStatus(
                        drivers.stream().map(DriverSummary::userId).toList(), OrderStatus.OUT_FOR_DELIVERY)
                .stream()
                .collect(Collectors.toMap(OrderRepository.DriverOrderCount::getDriverId,
                        OrderRepository.DriverOrderCount::getOrders));
        return drivers.stream()
                .map(driver -> new DriverResponse(driver.publicId(), driver.fullName(), driver.phone(),
                        out.getOrDefault(driver.userId(), 0L)))
                .toList();
    }
}
