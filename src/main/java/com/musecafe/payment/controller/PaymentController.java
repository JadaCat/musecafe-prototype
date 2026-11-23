package com.musecafe.payment.controller;

import com.musecafe.common.PayableType;
import com.musecafe.common.Role;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.routing.BaseController;
import com.musecafe.middleware.routing.Request;
import com.musecafe.middleware.routing.Response;
import com.musecafe.middleware.security.AuthenticationManager;
import com.musecafe.middleware.security.AuthorizationManager;
import com.musecafe.middleware.security.Session;
import com.musecafe.payment.service.PaymentService;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * FC-04 staff controller (UML D4). Guards: receipt, paymentHistory and cancelPending need BARISTA or MANAGER;
 * processRefund, rejectRefund, stalePending and resolvePending need MANAGER. This is the only authorization layer for
 * these actions (payment has no account dependency in D0).
 * <p>
 * Customers see their own payments through the owning module's controller (for example OrderController
 * paymentHistory), which can check ownership of the payable; this controller cannot, so it is staff-only.
 * {@code stalePending} takes {@code olderThanMinutes} (default 15).
 */
public class PaymentController extends BaseController {

    private PaymentService paymentService;

    public PaymentController(PaymentService paymentService, AuthenticationManager authenticationManager,
                             AuthorizationManager authorizationManager) {
        super(authenticationManager, authorizationManager);
        this.paymentService = Objects.requireNonNull(paymentService, "paymentService");
    }

    @Override
    public Response handle(Request request, String action) {
        try {
            switch (action) {
                case "receipt": return handleReceipt(request);
                case "paymentHistory": return handlePaymentHistory(request);
                case "cancelPending": return handleCancelPending(request);
                case "processRefund": return handleProcessRefund(request);
                case "rejectRefund": return handleRejectRefund(request);
                case "stalePending": return handleStalePending(request);
                case "resolvePending": return handleResolvePending(request);
                default: return Response.error(404, "Unknown action: " + action);
            }
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private Response handleReceipt(Request request) {
        requireRoles(request, Role.BARISTA, Role.MANAGER);
        return Response.ok(paymentService.getReceipt(request.getUuidParameter("paymentId")));
    }

    private Response handlePaymentHistory(Request request) {
        requireRoles(request, Role.BARISTA, Role.MANAGER);
        return Response.ok(paymentService.getPaymentHistory(request.getUuidParameter("payableId"),
                parsePayableType(request.getParameter("payableType"))));
    }

    private Response handleCancelPending(Request request) {
        Session session = requireRoles(request, Role.BARISTA, Role.MANAGER);
        paymentService.cancelPendingPayment(request.getUuidParameter("paymentId"), request.getParameter("reason"),
                session.getAccountId());
        return Response.ok(null);
    }

    private Response handleProcessRefund(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        return Response.ok(paymentService.processRefund(request.getUuidParameter("paymentId"),
                request.getUuidParameter("refundId"), session.getAccountId()));
    }

    private Response handleRejectRefund(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        paymentService.rejectRefund(request.getUuidParameter("paymentId"), request.getUuidParameter("refundId"),
                session.getAccountId(), request.getParameter("reason"));
        return Response.ok(null);
    }

    private Response handleStalePending(Request request) {
        requireRoles(request, Role.MANAGER);
        String minutes = request.getParameter("olderThanMinutes");
        long olderThan;
        try {
            olderThan = minutes == null ? 15 : Long.parseLong(minutes);
        } catch (NumberFormatException e) {
            throw new ValidationException("Invalid olderThanMinutes: " + minutes);
        }
        if (olderThan < 0) {
            throw new ValidationException("olderThanMinutes must not be negative");
        }
        return Response.ok(paymentService.findStalePendingCardPayments(LocalDateTime.now().minusMinutes(olderThan)));
    }

    private Response handleResolvePending(Request request) {
        Session session = requireRoles(request, Role.MANAGER);
        String approved = request.getParameter("approved");
        if (!"true".equals(approved) && !"false".equals(approved)) {
            throw new ValidationException("approved must be true or false");
        }
        return Response.ok(paymentService.resolvePendingCardPayment(request.getUuidParameter("paymentId"),
                Boolean.parseBoolean(approved), request.getParameter("processorReference"), session.getAccountId()));
    }

    private Session requireRoles(Request request, Role... roles) {
        Session session = requireSession(request);
        requireAnyRole(session, roles);
        return session;
    }

    private static PayableType parsePayableType(String value) {
        try {
            return PayableType.valueOf(Objects.requireNonNull(value, "payableType"));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ValidationException("Invalid payableType: " + value);
        }
    }
}
