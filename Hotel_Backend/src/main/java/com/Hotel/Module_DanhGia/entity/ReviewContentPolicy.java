package com.Hotel.Module_DanhGia.entity;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Explicit configuration only: no invented length limit or built-in offensive vocabulary. */
public final class ReviewContentPolicy {
    private final Integer maxCharacters;
    private final List<String> forbiddenTerms;
    public ReviewContentPolicy(Integer maxCharacters,List<String> forbiddenTerms){
        this.maxCharacters=maxCharacters;
        this.forbiddenTerms=forbiddenTerms==null?List.of():forbiddenTerms.stream()
            .map(term->term==null?"":normalize(term).strip()).distinct().toList();
    }
    public void requireConfigured(){
        if(!configured())
            throw new ReviewException(503,"REVIEW_POLICY_REQUIRED","Configure the review length limit and forbidden terms before accepting reviews.");
    }
    public boolean configured(){return maxCharacters!=null&&maxCharacters>0&&!forbiddenTerms.isEmpty()&&!forbiddenTerms.contains("");}
    public void validate(String content){
        requireConfigured();
        if(content==null)return;
        if(content.codePointCount(0,content.length())>maxCharacters)
            throw new ReviewException(400,"REVIEW_TOO_LONG","Review text exceeds the configured character limit.");
        String comparable=normalize(content);
        if(forbiddenTerms.stream().anyMatch(comparable::contains))
            throw new ReviewException(400,"INAPPROPRIATE_REVIEW_CONTENT","Please revise the review text.");
    }
    private static String normalize(String text){return Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);}
}
