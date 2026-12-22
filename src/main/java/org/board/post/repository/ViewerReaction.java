package org.board.post.repository;

/** 로그인한 내가 이 글에 좋아요를 눌렀는지·스크랩했는지(docs/50). PostRepository.findViewerReactions의 한 줄. */
public record ViewerReaction(Long postId, boolean liked, boolean bookmarked) {
}
