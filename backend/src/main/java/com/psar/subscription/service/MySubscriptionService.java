package com.psar.subscription.service;

import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.payment.dto.response.CustomerPaymentResponse;
import com.psar.payment.service.PaymentService;
import com.psar.subscription.dto.response.Membership;
import com.psar.subscription.dto.response.MySubscriptionResponse;
import com.psar.subscription.dto.response.SubscriptionListItemResponse;
import com.psar.subscription.dto.response.SubscriptionResponse;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.mapper.MySubscriptionMapper;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** A customer's own membership, history and periods. Someone else's period is a 404. */
@Service
@RequiredArgsConstructor
public class MySubscriptionService {

    static final int MAX_PAGE_SIZE = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserSubscriptionRepository subscriptionRepository;
    private final MembershipService membershipService;
    private final PaymentService paymentService;
    private final MySubscriptionMapper subscriptionMapper;
    private final Clock clock;

    /** Am I a member now (plan, until when), and my unpaid purchase if any. */
    @Transactional(readOnly = true)
    public MySubscriptionResponse me(Long userId) {
        Instant now = clock.instant();
        Membership membership = membershipService.membership(userId, now);
        SubscriptionResponse pending = subscriptionRepository.findByUserIdAndStatus(userId, SubscriptionStatus.PENDING)
                .map(s -> withPayment(s, now))
                .orElse(null);
        return new MySubscriptionResponse(membership.member(), membership.planName(), membership.memberUntil(),
                membership.freeCityDelivery(), pending);
    }

    /** Every period I bought, newest first (the sort parameter is ignored). */
    @Transactional(readOnly = true)
    public PageResponse<SubscriptionListItemResponse> history(Long userId, Pageable pageable) {
        Pageable page = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                NEWEST_FIRST);
        return PageResponse.from(subscriptionRepository.findByUserId(userId, page).map(subscriptionMapper::toListItem));
    }

    /** One of my periods with its payment's status; someone else's → 404. */
    @Transactional(readOnly = true)
    public SubscriptionResponse get(Long userId, UUID publicId) {
        return subscriptionRepository.findByPublicIdAndUserId(publicId, userId)
                .map(s -> withPayment(s, clock.instant()))
                .orElseThrow(() -> NotFoundException.of("Subscription"));
    }

    private SubscriptionResponse withPayment(UserSubscription subscription, Instant now) {
        CustomerPaymentResponse payment = paymentService.findForSubscription(subscription.getId())
                .map(view -> CustomerPaymentResponse.of(view, now))
                .orElse(null);
        return subscriptionMapper.toResponse(subscription, payment);
    }
}
