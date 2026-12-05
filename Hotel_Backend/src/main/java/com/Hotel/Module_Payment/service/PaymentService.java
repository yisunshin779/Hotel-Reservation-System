package com.Hotel.Module_Payment.service;

import com.Hotel.Module_Payment.entity.*;
import com.Hotel.Module_Payment.dto.*;
import com.Hotel.Module_Payment.repository.PaymentRepository;
import com.Hotel.Module_Report.security.ReportIdentityService.Identity;
import com.Hotel.Module_CheckInCheckOut.repository.StayRepository;
import com.Hotel.Module_CheckInCheckOut.service.CheckOutService;
import com.Hotel.Module_CheckInCheckOut.entity.Receptionist;
import com.Hotel.config.MockPaymentPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PaymentService {
    private final PaymentRepository repo;
    private final PaymentAuthContext auth;
    private final StayRepository ledger;
    private final CheckOutService checkout;
    private final MockPaymentPolicy mock;
    private final com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities;
    private final com.Hotel.Module_CheckInCheckOut.service.BillingService billing;
    public PaymentService(PaymentRepository repo,PaymentAuthContext auth,StayRepository ledger,CheckOutService checkout,MockPaymentPolicy mock,
            com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities,com.Hotel.Module_CheckInCheckOut.service.BillingService billing) {
        this.repo=repo; this.auth=auth; this.ledger=ledger; this.checkout=checkout; this.mock=mock;this.identities=identities;this.billing=billing;
    }
    /** Refuses a simulated QR write before the reservation lock and before any row is written. */
    private void requireMockAllowed() {
        if(!mock.allows("MOCK_QR")) throw PaymentException.conflict(MockPaymentPolicy.DISABLED_CODE,MockPaymentPolicy.DISABLED_MESSAGE);
    }
    public long resolveReservationId(String reference) {
        return repo.resolveReservationId(reference);
    }

    @Transactional
    public PaymentSummary cancelUnpaidHold(long id, Identity actor) {
        var reservation = repo.reservation(id, true);
        auth.owner(reservation, actor);
        boolean cancelled = "CANCELLED".equals(reservation.status());
        if ((!cancelled && !"PENDING_PAYMENT".equals(reservation.status())) || repo.paid(id).signum() > 0) {
            throw PaymentException.conflict("RESERVATION_NOT_CANCELLABLE", "Only an unpaid hold can be cancelled");
        }
        repo.latest(id).filter(intent -> "ACTIVE".equals(intent.state())).ifPresent(repo::cancel);
        if (!cancelled) {
            repo.cancelHold(id);
        }
        return summary(repo.reservation(id, false), repo.latest(id).orElse(null));
    }
    private boolean expired(PaymentReservation r,Instant now) {
        return "PENDING_PAYMENT".equals(r.status()) && (r.holdExpiresAt()==null || !now.isBefore(r.holdExpiresAt()));
    }
    private void payable(PaymentReservation r) {
        if(!java.util.Set.of("PENDING_PAYMENT","CONFIRMED").contains(r.status())) throw PaymentException.conflict("INVALID_RESERVATION_STATE","Reservation cannot accept advance or supplemental payment");
        // Database wall clock is read after acquiring the row lock, including time spent waiting.
        if(expired(r,repo.now())) throw PaymentException.conflict("HOLD_EXPIRED","The 15 minute hold has expired");
    }
    private BigDecimal payableAmount(PaymentReservation r,PaymentPlan plan) {
        return plan.amount(r.total()).subtract(repo.paid(r.id())).add(repo.allocatedRefunds(r.id()));
    }
    private PaymentSummary summary(PaymentReservation r,PaymentIntent intent) {
        var paid=repo.paid(r.id());
        var now=repo.now();
        var view=intent==null?null:new PaymentSummary.IntentView(intent.id(),intent.paymentId(),
            "CASH".equals(intent.method())?PaymentMethod.CASH:PaymentMethod.QR,intent.plan(),intent.state(),
            intent.paymentStatus(),intent.amount(),intent.obligationKey(),
            "MOCK_QR".equals(intent.method())?"MOCK|"+r.code()+"|"+intent.amount().toPlainString()+"|"+intent.id():null);
        boolean holdExpired=expired(r,now) || ("CANCELLED".equals(r.status()) && repo.cancelledByHoldTimeout(r.id()));
        BigDecimal remaining=holdExpired && paid.signum()==0 ? BigDecimal.ZERO : r.total().subtract(paid).add(repo.allocatedRefunds(r.id()));
        return new PaymentSummary(r.id(),r.code(),r.status(),r.holdExpiresAt(),now,holdExpired,r.total(),
            PaymentPlan.DEPOSIT.amount(r.total()),paid,remaining,view,repo.notification(r.id()));
    }
    private static String auditPayment(PaymentIntent intent) {
        return "{\"paymentId\":"+intent.paymentId()+",\"amount\":"+intent.amount().toPlainString()
            +",\"method\":\""+intent.method()+"\",\"plan\":\""+intent.plan().name()
            +"\",\"intentState\":\""+intent.state()+"\",\"paymentStatus\":\""+intent.paymentStatus()+"\"}";
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PaymentSummary options(long id,Identity actor) {
        var r=repo.reservation(id,false);
        if(Long.valueOf(actor.id()).equals(r.ownerUserId())) auth.owner(r,actor); else auth.receptionist(r,actor);
        return summary(r,repo.latest(id).orElse(null));
    }
    @Transactional
    public PaymentSummary select(long id,SelectPaymentRequest request,Identity actor) {
        if(request.method()==PaymentMethod.QR) requireMockAllowed();
        var r=repo.reservation(id,true); auth.owner(r,actor);
        var previous=repo.latest(id).orElse(null);
        String method=request.method()==PaymentMethod.QR?"MOCK_QR":"CASH";
        BigDecimal amount=payableAmount(r,request.plan());
        if(previous!=null && "COMPLETED".equals(previous.state()) && previous.method().equals(method) && previous.plan()==request.plan()
                && (("PAID".equals(previous.paymentStatus()) && amount.signum()<=0)
                    || ("UNPAID".equals(previous.paymentStatus()) && previous.amount().compareTo(amount)==0)))return summary(r,previous);
        payable(r);
        if(amount.signum()<=0) throw PaymentException.conflict("INVALID_PAYMENT_AMOUNT","The payable amount must be positive");
        if(previous!=null && ("ACTIVE".equals(previous.state()) || ("COMPLETED".equals(previous.state()) && "UNPAID".equals(previous.paymentStatus())))) {
            if(previous.method().equals(method) && previous.plan()==request.plan() && previous.amount().compareTo(amount)==0)
                return summary(r,previous);
            repo.cancel(previous);
        }
        // Do not silently create a second obligation on top of another prepayment writer.
        if("PENDING_PAYMENT".equals(r.status()) && repo.paid(id).signum()>0) throw PaymentException.conflict("PAYMENT_STATE_CONFLICT","A payment is already recorded for this reservation");
        var intent=repo.create(id,request.method(),request.plan(),amount);
        if(request.method()==PaymentMethod.CASH) { if("PENDING_PAYMENT".equals(r.status()))repo.confirm(id,true); repo.complete(intent); }
        var current=repo.intent(id,intent.id());
        ledger.audit(actor.id(),id,"PAYMENT_METHOD_SELECTED",auditPayment(current));
        return summary(repo.reservation(id,false),current);
    }
    @Transactional
    public PaymentSummary confirmQr(long id,UUID intentId,Identity actor) {
        requireMockAllowed();
        var r=repo.reservation(id,true); auth.owner(r,actor);
        var intent=repo.intent(id,intentId);
        if(!"MOCK_QR".equals(intent.method())) throw PaymentException.conflict("INVALID_PAYMENT_METHOD","Select QR before confirming");
        if("PAID".equals(intent.paymentStatus())) return summary(r,intent);
        payable(r);
        if(!"ACTIVE".equals(intent.state()) || !"PENDING".equals(intent.paymentStatus()))
            throw PaymentException.conflict("PAYMENT_SELECTION_INACTIVE","The QR selection was cancelled or replaced");
        if("PENDING_PAYMENT".equals(r.status()) && repo.paid(id).signum()>0) throw PaymentException.conflict("PAYMENT_STATE_CONFLICT","Another payment is already recorded");
        if(intent.amount().compareTo(payableAmount(r,intent.plan()))!=0)
            throw PaymentException.conflict("PRICE_CHANGED","Select the payment method again to review the updated amount");
        ledger.recordPayment(id,intent.amount(),intent.method(),intent.obligationKey(),actor.id(),repo.now());
        repo.complete(intent); repo.confirm(id,false);
        var current=repo.intent(id,intentId);
        ledger.audit(actor.id(),id,"MOCK_QR_CONFIRMED",auditPayment(current));
        return summary(repo.reservation(id,false),current);
    }
    @Transactional
    public PaymentSummary cancelQr(long id,UUID intentId,Identity actor) {
        requireMockAllowed();
        var r=repo.reservation(id,true); auth.owner(r,actor);
        var intent=repo.intent(id,intentId);
        if(!"MOCK_QR".equals(intent.method()) || "PAID".equals(intent.paymentStatus()))
            throw PaymentException.conflict("PAYMENT_STATE_CONFLICT","Only an unpaid QR selection can be cancelled");
        if("ACTIVE".equals(intent.state())) {
            repo.cancel(intent); ledger.audit(actor.id(),id,"MOCK_QR_CANCELLED",auditPayment(repo.intent(id,intentId)));
        }
        return summary(r,repo.intent(id,intentId));
    }
    @Transactional
    public PaymentSummary collectCash(long id,UUID intentId,CashCollectionRequest request,Identity actor) {
        var r=repo.reservation(id,true); auth.receptionist(r,actor);
        if(!Boolean.TRUE.equals(request.cashReceived())) throw new PaymentException(400,"CASH_NOT_RECEIVED","Confirm that cash was actually received");
        var intent=repo.intent(id,intentId);
        if(!"CASH".equals(intent.method()) || !"COMPLETED".equals(intent.state()))
            throw PaymentException.conflict("CASH_OBLIGATION_REQUIRED","Reservation has no selected cash obligation");
        if("PAID".equals(intent.paymentStatus())) return summary(r,intent);
        if(!"UNPAID".equals(intent.paymentStatus()) || !("CONFIRMED".equals(r.status()) || "CHECKED_IN".equals(r.status())))
            throw PaymentException.conflict("INVALID_RESERVATION_STATE","Cash cannot be collected for this reservation");
        if("CHECKED_IN".equals(r.status())) {
            checkout.payment(id,intent.amount(),intent.method(),intent.obligationKey(),new Receptionist(actor.id(),r.branchId(),actor.role()));
        } else {
            var balance=r.total().subtract(repo.paid(id)).add(repo.allocatedRefunds(id));
            if(intent.amount().compareTo(balance)>0) throw PaymentException.conflict("OVERPAYMENT","Cash exceeds the remaining balance");
            ledger.recordPayment(id,intent.amount(),intent.method(),intent.obligationKey(),actor.id(),repo.now());
        }
        ledger.audit(actor.id(),id,"CASH_COLLECTED",auditPayment(repo.intent(id,intentId)));
        return summary(r,repo.intent(id,intentId));
    }
    public record CollectedPayment(long reservationId,String code,String reservationStatus,long paymentId,BigDecimal amount,String method,String businessKey,
        boolean changed,BigDecimal paidAmount,BigDecimal remainingAmount){}
    /** UC15 calls this directly, sharing the UC08/UC19 obligation writer rather than running a new payment selection. */
    @Transactional
    public CollectedPayment recordCollectedPayment(String code,BigDecimal amount,String method,String businessKey,boolean received,boolean independentObligation,
            String email,com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session session,String ip){
        if(!received)throw new PaymentException(400,"PAYMENT_NOT_RECEIVED","Confirm that this amount was actually collected.");
        if(amount==null||amount.signum()<=0||amount.scale()>2||amount.precision()>14||businessKey==null||!businessKey.matches("[A-Za-z0-9:_-]{8,100}")
            ||!java.util.Set.of("CASH","MOCK_QR","MOCK_CARD").contains(method==null?"":method))
            throw new PaymentException(400,"INVALID_PAYMENT","Amount, payment method and business key must be valid.");
        if(!mock.allows(method))throw PaymentException.conflict(MockPaymentPolicy.DISABLED_CODE,MockPaymentPolicy.DISABLED_MESSAGE);
        var actor=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        var r=repo.staffReservation(code,"ADMIN".equals(actor.role())?null:actor.branchId());
        if(!java.util.Set.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN").contains(r.status()))throw PaymentException.conflict("INVALID_RESERVATION_STATE","This reservation cannot accept counter collection.");
        var before=repo.obligation(businessKey);
        if(before.isEmpty()&&!independentObligation)throw PaymentException.conflict("PAYMENT_OBLIGATION_REQUIRED","Select an existing payment obligation or explicitly identify a new independent collection.");
        if(before.isPresent()&&(before.get().reservationId()!=r.id()||before.get().amount().compareTo(amount)!=0||!before.get().method().equals(method)))
            throw PaymentException.conflict("PAYMENT_KEY_CONFLICT","This business key represents another payment obligation.");
        boolean pending="PENDING_PAYMENT".equals(r.status());
        if(pending){
            if(expired(r,repo.now()))throw PaymentException.conflict("HOLD_EXPIRED","The pending hold expired before counter collection.");
            BigDecimal additional=before.isPresent()&&"PAID".equals(before.get().status())?BigDecimal.ZERO:amount;
            if(repo.paid(r.id()).add(additional).subtract(repo.allocatedRefunds(r.id())).compareTo(PaymentPlan.DEPOSIT.amount(r.total()))<0)
                throw PaymentException.conflict("DEPOSIT_REQUIRED","Counter collection must reach the required 30 percent deposit before confirming a pending booking.");
        }
        boolean changed=ledger.recordPayment(r.id(),amount,method,businessKey,actor.id(),repo.now());
        BigDecimal remaining="CHECKED_IN".equals(r.status())?billing.calculate(ledger.reservation(r.id(),false)).remainingAmount():r.total().subtract(repo.paid(r.id())).add(repo.allocatedRefunds(r.id()));
        if(changed&&remaining.signum()<0)throw PaymentException.conflict("OVERPAYMENT","Collection exceeds the remaining balance.");
        if(pending)repo.confirm(r.id(),"CASH".equals(method));
        String state=pending?"CONFIRMED":r.status();
        var payment=repo.obligation(businessKey).orElseThrow();
        if(changed||pending)repo.auditCollection(r.id(),r.status(),state,before.orElse(null),payment,actor.id(),ip);
        return new CollectedPayment(r.id(),r.code(),state,payment.id(),payment.amount(),payment.method(),businessKey,changed||pending,repo.paid(r.id()),remaining);
    }
}
