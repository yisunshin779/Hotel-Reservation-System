package com.Hotel.Module_Phong.controller;

import com.Hotel.Module_Phong.entity.*;
import com.Hotel.Module_Phong.entity.RoomCatalogue.*;
import com.Hotel.Module_Phong.service.RoomCatalogueService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/room-catalogue")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class RoomController {
    private final RoomCatalogueService service;
    public RoomController(RoomCatalogueService service){this.service=service;}
    private Session session(Authentication a){return a.getDetails() instanceof Session s?s:null;}
    @GetMapping("/branches/{branch}/rooms") public List<Target> rooms(Authentication a,@PathVariable long branch){return service.list(a.getName(),session(a),Kind.ROOM,branch);}
    @GetMapping("/branches/{branch}/room-types") public List<Target> types(Authentication a,@PathVariable long branch){return service.list(a.getName(),session(a),Kind.ROOM_TYPE,branch);}
    @PostMapping("/rooms/{id}/deactivate") public Result room(Authentication a,@PathVariable long id){return service.deactivate(a.getName(),session(a),Kind.ROOM,id);}
    @PostMapping("/room-types/{id}/deactivate") public Result type(Authentication a,@PathVariable long id){return service.deactivate(a.getName(),session(a),Kind.ROOM_TYPE,id);}
    @ExceptionHandler(RoomCatalogueException.class) public org.springframework.http.ResponseEntity<?> conflict(RoomCatalogueException ex){var body=new LinkedHashMap<String,Object>();body.put("code",ex.code());body.put("message",ex.getMessage());body.putAll(ex.details());return org.springframework.http.ResponseEntity.status(ex.status()).body(body);}
    @ExceptionHandler(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class) public org.springframework.http.ResponseEntity<?> denied(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException ex){return org.springframework.http.ResponseEntity.status(403).body(Map.of("code",ex.code(),"message",ex.getMessage()));}
}
