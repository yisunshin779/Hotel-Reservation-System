package com.Hotel.Module_DanhGia.entity;

/** UC12 overall rating plus the four criteria named in the report. */
public record ReviewDraft(Integer score,Integer cleanliness,Integer locationScore,Integer serviceScore,
        Integer amenitiesScore,String content) {
    public void validate(ReviewContentPolicy policy){
        policy.requireConfigured();
        if(score==null)throw new ReviewException(400,"REVIEW_SCORE_REQUIRED","Overall rating is required.");
        for(Integer rating:new Integer[]{score,cleanliness,locationScore,serviceScore,amenitiesScore})
            if(rating!=null&&(rating<1||rating>5))throw new ReviewException(400,"INVALID_REVIEW_SCORE","Ratings must be between 1 and 5.");
        policy.validate(content);
    }
}
