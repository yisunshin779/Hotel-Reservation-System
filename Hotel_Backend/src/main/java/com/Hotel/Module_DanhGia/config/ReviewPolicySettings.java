package com.Hotel.Module_DanhGia.config;

import com.Hotel.Module_DanhGia.entity.ReviewContentPolicy;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** D11: leaving these settings absent keeps review writes unavailable, not the rest of the hotel. */
@Component
@ConfigurationProperties(prefix="hotel.reviews")
public class ReviewPolicySettings {
    private Integer maxCommentCharacters;
    private List<String> forbiddenTerms;
    public Integer getMaxCommentCharacters(){return maxCommentCharacters;}
    public void setMaxCommentCharacters(Integer value){maxCommentCharacters=value;}
    public List<String> getForbiddenTerms(){return forbiddenTerms;}
    public void setForbiddenTerms(List<String> value){forbiddenTerms=value;}
    public ReviewContentPolicy policy(){return new ReviewContentPolicy(maxCommentCharacters,forbiddenTerms);}
}
