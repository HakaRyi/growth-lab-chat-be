package com.go.go.chat.entities;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Embedded GIPHY GIF metadata stored directly inside {@link ChatMessageDocument}. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageGif {

    private String provider;

    private String gifId;

    private String title;

    private String url;

    private String previewUrl;

    private int width;

    private int height;
}
