package com.liskovsoft.mediaserviceinterfaces.data;

public interface ChatItem {
    String getId();
    String getMessage();
    String getAuthorName();
    String getAuthorPhoto();

    /**
     * Phone: the message in its parts, each {text, image url}: text, or one of YouTube's own emoji (an image, with its
     * shortcut as text). Null when the message has no such emoji (getMessage then has it all).
     */
    default java.util.List<String[]> getMessageParts() {
        return null;
    }
}
