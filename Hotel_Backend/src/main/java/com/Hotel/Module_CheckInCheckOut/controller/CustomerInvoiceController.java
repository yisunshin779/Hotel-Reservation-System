package com.Hotel.Module_CheckInCheckOut.controller;

import com.Hotel.Module_CheckInCheckOut.dto.InvoiceResponseDTO;
import com.Hotel.Module_CheckInCheckOut.service.CustomerInvoiceService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings/mine/{code}/invoice")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class CustomerInvoiceController {
    private final CustomerInvoiceService invoices;
    public CustomerInvoiceController(CustomerInvoiceService invoices){this.invoices=invoices;}
    private Session session(Authentication authentication){return authentication!=null&&authentication.getDetails() instanceof Session s?s:null;}

    @GetMapping
    public InvoiceResponseDTO invoice(Authentication authentication,@PathVariable String code){
        return InvoiceResponseDTO.from(invoices.get(session(authentication),code));
    }
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(Authentication authentication,@PathVariable String code){
        var invoice=InvoiceResponseDTO.from(invoices.get(session(authentication),code));
        return ResponseEntity.ok().contentType(new MediaType("text","html",StandardCharsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=invoice-"+invoice.id()+".html")
            .header("Content-Security-Policy","default-src 'none'; style-src 'unsafe-inline'; sandbox")
            .cacheControl(CacheControl.noStore()).body(InvoiceView.html(invoice).getBytes(StandardCharsets.UTF_8));
    }
}
