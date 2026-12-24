-- 회원 프로필(docs/53). 이미지 파일은 첨부(docs/42)와 같은 폴더에 서버가 만든 이름(UUID)으로 두고, 여기에는 이름과 확인한 형식만 둔다.
alter table member add column bio varchar(200);
alter table member add column profile_image_name varchar(36);
alter table member add column profile_image_type varchar(20);
