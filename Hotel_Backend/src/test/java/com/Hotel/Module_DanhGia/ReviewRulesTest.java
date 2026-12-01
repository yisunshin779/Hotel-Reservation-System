package com.Hotel.Module_DanhGia;

import com.Hotel.Module_DanhGia.entity.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReviewRulesTest {
    private final LocalDate checkout=LocalDate.of(2026,11,1);
    private final Instant submitted=Instant.parse("2026-11-29T10:00:00Z");
    private ReviewContentPolicy policy(int limit){return new ReviewContentPolicy(limit,List.of("blocked phrase"));}
    private void code(String expected,Runnable action){assertEquals(expected,assertThrows(ReviewException.class,action::run).code());}
    @Test void createsThroughDayThirtyButNeverDuplicatesOrBeforeCheckout(){
        var rule=new ReviewEligibility(7,"CHECKED_OUT",checkout,null);
        assertDoesNotThrow(()->rule.requireCreate(7,checkout));
        assertDoesNotThrow(()->rule.requireCreate(7,checkout.plusDays(30)));
        code("REVIEW_CREATE_WINDOW_CLOSED",()->rule.requireCreate(7,checkout.plusDays(31)));
        code("REVIEW_CREATE_WINDOW_CLOSED",()->rule.requireCreate(7,checkout.minusDays(1)));
        code("REVIEW_ALREADY_EXISTS",()->new ReviewEligibility(7,"CHECKED_OUT",checkout,submitted).requireCreate(7,checkout));
    }
    @Test void ownerAndCheckoutAreRequiredForBothOperations(){
        var rule=new ReviewEligibility(7,"CHECKED_OUT",checkout,submitted);
        code("REVIEW_FORBIDDEN",()->rule.requireEdit(8,submitted));
        code("REVIEW_FORBIDDEN",()->rule.requireCreate(8,checkout));
        for(String state:List.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN","CANCELLED","NO_SHOW")){
            var other=new ReviewEligibility(7,state,checkout,submitted);
            code("REVIEW_NOT_CHECKED_OUT",()->other.requireCreate(7,checkout));
            code("REVIEW_NOT_CHECKED_OUT",()->other.requireEdit(7,submitted));
        }
    }
    @Test void editsUseOriginalSubmissionEvenAfterTheThirtyDayCreationWindow(){
        var rule=new ReviewEligibility(7,"CHECKED_OUT",checkout,submitted);
        assertDoesNotThrow(()->rule.requireEdit(7,submitted.plus(Duration.ofDays(7))));
        code("REVIEW_EDIT_WINDOW_CLOSED",()->rule.requireEdit(7,submitted.plus(Duration.ofDays(7)).plusNanos(1)));
        code("REVIEW_EDIT_WINDOW_CLOSED",()->rule.requireEdit(7,submitted.minusNanos(1)));
        code("REVIEW_NOT_FOUND",()->new ReviewEligibility(7,"CHECKED_OUT",checkout,null).requireEdit(7,submitted));
    }
    @Test void noImplicitContentPolicyCanAcceptReviews(){
        for(var policy:List.of(new ReviewContentPolicy(null,null),new ReviewContentPolicy(100,List.of()),
                new ReviewContentPolicy(0,List.of("term")),new ReviewContentPolicy(100,Arrays.asList("term",null)))){
            code("REVIEW_POLICY_REQUIRED",()->new ReviewDraft(5,null,null,null,null,null).validate(policy));
        }
    }
    @Test void overallScoreIsRequiredAndEveryProvidedCriterionMustBeOneToFive(){
        code("REVIEW_SCORE_REQUIRED",()->new ReviewDraft(null,null,null,null,null,null).validate(policy(100)));
        for(var draft:List.of(new ReviewDraft(0,null,null,null,null,null),new ReviewDraft(5,6,null,null,null,null),
            new ReviewDraft(5,null,0,null,null,null),new ReviewDraft(5,null,null,6,null,null),new ReviewDraft(5,null,null,null,0,null)))
            code("INVALID_REVIEW_SCORE",()->draft.validate(policy(100)));
        assertDoesNotThrow(()->new ReviewDraft(1,2,3,4,5,null).validate(policy(100)));
    }
    @Test void limitCountsUnicodeCharactersAndIncludesTheExactBoundary(){
        assertDoesNotThrow(()->policy(2).validate("😀é"));
        code("REVIEW_TOO_LONG",()->policy(2).validate("😀éa"));
    }
    @Test void configuredTermsAreLiteralCaseInsensitiveAndCompatibilityNormalized(){
        code("INAPPROPRIATE_REVIEW_CONTENT",()->policy(100).validate("A BLOCKED PHRASE here"));
        code("INAPPROPRIATE_REVIEW_CONTENT",()->new ReviewContentPolicy(100,List.of("abc")).validate("ＡＢＣ"));
        var literal=new ReviewContentPolicy(100,List.of("a.b"));
        assertDoesNotThrow(()->literal.validate("axb"));
        code("INAPPROPRIATE_REVIEW_CONTENT",()->literal.validate("a.b"));
    }
    @Test void applicationConfigurationHasNoDefaultLimitOrVocabulary(){
        var runner=new org.springframework.boot.test.context.runner.ApplicationContextRunner()
            .withUserConfiguration(PolicyConfig.class);
        runner.run(context->code("REVIEW_POLICY_REQUIRED",()->context.getBean(com.Hotel.Module_DanhGia.config.ReviewPolicySettings.class).policy().validate("Fine")));
        runner.withPropertyValues("hotel.reviews.max-comment-characters=25","hotel.reviews.forbidden-terms[0]=configured phrase")
            .run(context->{
                var policy=context.getBean(com.Hotel.Module_DanhGia.config.ReviewPolicySettings.class).policy();
                assertDoesNotThrow(()->policy.validate("Fine"));
                code("INAPPROPRIATE_REVIEW_CONTENT",()->policy.validate("configured phrase"));
            });
    }
    @org.springframework.context.annotation.Configuration(proxyBeanMethods=false)
    @org.springframework.boot.context.properties.EnableConfigurationProperties(com.Hotel.Module_DanhGia.config.ReviewPolicySettings.class)
    static class PolicyConfig {}
}
