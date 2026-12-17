package org.board.attachment.storage;

import org.springframework.core.io.Resource;

import java.io.InputStream;

/**
 * 첨부 파일의 바이트를 두는 곳(docs/42). 지금은 로컬 디스크({@link LocalAttachmentStorage})이고,
 * 나중에 S3 같은 외부 저장소로 바꿀 때 이 인터페이스만 새로 구현한다. name은 서버가 만든 이름(UUID)이다.
 */
public interface AttachmentStorage {

    void store(String name, InputStream content);

    Resource load(String name);

    /** 없으면 아무 일도 하지 않는다. */
    void delete(String name);
}
