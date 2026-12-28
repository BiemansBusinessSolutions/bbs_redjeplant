-- 0004_photo_vote: likes and dislikes of the gallery photos. Never edit after merge; add a new file.
-- voter is a random number that a device makes for one photo, so votes for different photos cannot be put together.

CREATE TABLE photo_vote (
    photo BINARY(16) NOT NULL,
    voter BINARY(16) NOT NULL,
    vote  TINYINT NOT NULL,
    PRIMARY KEY (photo, voter)
) ENGINE=InnoDB DEFAULT CHARSET=ascii;
