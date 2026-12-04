package com.Hotel.Module_Phong.entity;

import com.Hotel.Module_Phong.entity.RoomCatalogue.*;
import java.util.*;
import java.math.BigDecimal;

public final class RoomDrafts {
    private RoomDrafts(){}
    private static String clean(String value){return value==null||value.isBlank()?null:value.strip();}
    private static boolean amount(BigDecimal value,int digits){return value!=null&&value.signum()>0&&value.scale()<=2&&value.precision()-value.scale()<=digits;}
    private static void reject(Map<String,String> errors){if(!errors.isEmpty())throw new RoomCatalogueException(400,"INVALID_ROOM_CATALOGUE","Invalid room data.",Map.of("errors",errors));}
    public static TypeDraft type(TypeDraft input){
        var errors=new LinkedHashMap<String,String>();if(input==null)throw new RoomCatalogueException(400,"INVALID_ROOM_TYPE","Room type data is required.",Map.of());
        String name=clean(input.name()),bed=clean(input.bedType());
        if(name==null||name.length()>120)errors.put("name","Name is required, at most 120 characters.");
        if(input.capacity()<=0)errors.put("capacity","Capacity must be positive.");
        if(!amount(input.basePrice(),12))errors.put("basePrice","A positive base price within numeric(14,2) is required.");
        if(input.areaM2()!=null&&!amount(input.areaM2(),5))errors.put("areaM2","Area must be positive and within numeric(7,2).");
        if(bed!=null&&bed.length()>80)errors.put("bedType","Bed type is at most 80 characters.");
        List<String> images=input.images()==null?List.of():input.images();
        for(int i=0;i<images.size();i++)if(clean(images.get(i))==null)errors.put("images["+i+"]","Image reference must not be empty.");
        reject(errors);return new TypeDraft(name,clean(input.description()),input.capacity(),input.basePrice().setScale(2),input.areaM2()==null?null:input.areaM2().setScale(2),bed,clean(input.amenities()),clean(input.viewDescription()),images.stream().map(String::strip).toList(),input.expectedVersion());
    }
    public static RoomDraft room(RoomDraft input){
        var errors=new LinkedHashMap<String,String>();if(input==null)throw new RoomCatalogueException(400,"INVALID_ROOM","Room data is required.",Map.of());
        String number=clean(input.roomNumber()),view=clean(input.viewDirection());
        if(number==null||number.length()>20)errors.put("roomNumber","Room number is required, at most 20 characters.");
        if(input.floor()==null)errors.put("floor","Floor is required.");
        if(input.roomTypeId()<=0)errors.put("roomTypeId","A valid room type is required.");
        if(view!=null&&view.length()>80)errors.put("viewDirection","View direction is at most 80 characters.");
        reject(errors);return new RoomDraft(number,input.floor(),input.roomTypeId(),view,input.expectedVersion());
    }
}
