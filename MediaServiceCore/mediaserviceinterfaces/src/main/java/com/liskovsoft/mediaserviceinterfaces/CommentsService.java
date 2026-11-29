package com.liskovsoft.mediaserviceinterfaces;

import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import io.reactivex.Observable;

public interface CommentsService {
    Observable<CommentGroup> getCommentsObserve(String key);
    Observable<Void> toggleLikeObserve(String key);
    Observable<Void> toggleDislikeObserve(String key);

    /** Phone: posts a top-level comment on the video with the signed-in account; emits the new comment. */
    Observable<CommentItem> createCommentObserve(String videoId, String commentText);

    /** Phone: replies to a top-level comment; emits the new reply. */
    Observable<CommentItem> createReplyObserve(String videoId, String parentCommentId, String commentText);

    /** Phone: deletes one of the signed-in account's comments or replies. */
    Observable<Void> deleteCommentObserve(String videoId, String commentId);
}
