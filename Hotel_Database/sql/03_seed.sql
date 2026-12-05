SET search_path=hotel,public;
INSERT INTO roles(code,name) VALUES ('GUEST','Khách hàng'),('RECEPTIONIST','Lễ tân'),('HOUSEKEEPING','Buồng phòng'),('MANAGER','Quản lý chi nhánh'),('ADMIN','Quản trị chuỗi')
ON CONFLICT (code) DO NOTHING;
INSERT INTO branches(name,address,city,phone) VALUES ('Hà Nội Central','12 Hàng Bài, Hoàn Kiếm, Hà Nội','Hà Nội','024 3825 0001'),('Đà Nẵng Riverside','88 Võ Nguyên Giáp, Sơn Trà, Đà Nẵng','Đà Nẵng','0236 3912 002'),('Sài Gòn Grand','45 Lê Lợi, Quận 1, TP.HCM','TP.HCM','028 3822 0003');
INSERT INTO room_types(branch_id,name,capacity,base_price,area_m2,bed_type,description) SELECT id,'Standard',2,850000,25,'Giường đôi Queen','Phòng tiêu chuẩn ấm áp, đầy đủ tiện nghi' FROM branches;
INSERT INTO room_types(branch_id,name,capacity,base_price,area_m2,bed_type,description) SELECT id,'Deluxe',3,1350000,32,'Giường đôi King','Phòng cao cấp tầm nhìn thoáng đẹp' FROM branches;
INSERT INTO room_types(branch_id,name,capacity,base_price,area_m2,bed_type,description) SELECT id,'Suite',4,2800000,60,'Giường Super King & Sofa','Phòng suite sang trọng có phòng khách riêng' FROM branches;
INSERT INTO rooms(branch_id,room_type_id,room_number,floor)
 SELECT b.id,t.id,f::text||lpad(s::text,2,'0'),f
 FROM branches b
 CROSS JOIN generate_series(1,5) f
 CROSS JOIN generate_series(1,12) s
 JOIN room_types t ON t.branch_id=b.id AND t.name=(CASE WHEN s<=6 THEN 'Standard' WHEN s<=10 THEN 'Deluxe' ELSE 'Suite' END);
INSERT INTO customers(full_name,email,phone) VALUES ('Nguyễn Văn A','demo-a@example.com','0900000001'),('Trần Thị B','demo-b@example.com','0900000002');
INSERT INTO services(branch_id,category,name,unit,current_price)
 SELECT id,'Giặt ủi','Giặt áo','cái',35000 FROM branches;
INSERT INTO services(branch_id,category,name,unit,current_price)
 SELECT id,'Minibar','Nước suối','chai',15000 FROM branches;
INSERT INTO promotions(code,name,kind,amount,max_discount,starts_at,ends_at,max_uses,per_customer_limit)
 VALUES('WELCOME10','Giảm 10%','PERCENT',10,500000,now()-interval '1 year',now()+interval '1 year',1000,2);
