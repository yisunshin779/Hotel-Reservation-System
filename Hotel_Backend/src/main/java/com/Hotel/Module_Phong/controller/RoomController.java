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
    @GetMapping("/rooms/{id}") public Detail roomDetail(Authentication a,@PathVariable long id){return service.detail(a.getName(),session(a),Kind.ROOM,id);}
    @GetMapping("/room-types/{id}") public Detail typeDetail(Authentication a,@PathVariable long id){return service.detail(a.getName(),session(a),Kind.ROOM_TYPE,id);}
    @PostMapping("/branches/{branch}/rooms") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Detail createRoom(Authentication a,@PathVariable long branch,@RequestBody RoomDraft draft){return service.createRoom(a.getName(),session(a),branch,draft);}
    @PostMapping("/branches/{branch}/room-types") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Detail createType(Authentication a,@PathVariable long branch,@RequestBody TypeDraft draft){return service.createType(a.getName(),session(a),branch,draft);}
    @PutMapping("/rooms/{id}") public Detail editRoom(Authentication a,@PathVariable long id,@RequestBody RoomDraft draft){return service.updateRoom(a.getName(),session(a),id,draft);}
    @PutMapping("/room-types/{id}") public Detail editType(Authentication a,@PathVariable long id,@RequestBody TypeDraft draft){return service.updateType(a.getName(),session(a),id,draft);}
    @PostMapping("/rooms/{id}/deactivate") public Result room(Authentication a,@PathVariable long id){return service.deactivate(a.getName(),session(a),Kind.ROOM,id);}
    @PostMapping("/room-types/{id}/deactivate") public Result type(Authentication a,@PathVariable long id){return service.deactivate(a.getName(),session(a),Kind.ROOM_TYPE,id);}
    @ExceptionHandler(RoomCatalogueException.class) public org.springframework.http.ResponseEntity<?> conflict(RoomCatalogueException ex){var body=new LinkedHashMap<String,Object>();body.put("code",ex.code());body.put("message",ex.getMessage());body.putAll(ex.details());return org.springframework.http.ResponseEntity.status(ex.status()).body(body);}
    @ExceptionHandler(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException.class) public org.springframework.http.ResponseEntity<?> denied(com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException ex){return org.springframework.http.ResponseEntity.status(403).body(Map.of("code",ex.code(),"message",ex.getMessage()));}
}
