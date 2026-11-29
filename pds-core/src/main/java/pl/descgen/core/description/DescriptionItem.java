package pl.descgen.core.description;

import java.util.Objects;

/** One column of a description section: text or an image. */
public sealed interface DescriptionItem permits DescriptionItem.Text, DescriptionItem.Image {

    /**
     * HTML text using only the Allegro tag whitelist.
     *
     * @param html the content
     */
    record Text(String html) implements DescriptionItem {

        public Text {
            Objects.requireNonNull(html, "html");
        }
    }

    /**
     * An image, referenced by product image id; mapped to a gallery URL when rendered.
     *
     * @param imageId product image id, e.g. {@code img-2}
     */
    record Image(String imageId) implements DescriptionItem {

        public Image {
            Objects.requireNonNull(imageId, "imageId");
        }
    }
}
