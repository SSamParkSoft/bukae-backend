ALTER TABLE projects
    DROP CONSTRAINT IF EXISTS projects_category_check;

UPDATE projects
SET category = CASE category
    WHEN 'INFORMATION_TUTORIAL' THEN 'INFORMATION'
    WHEN 'PERSONAL_BRANDING' THEN 'SELF_NARRATIVE'
    WHEN 'VENUE_PROMOTION' THEN 'PRODUCT_PROMOTION'
    WHEN 'ENTERTAINMENT' THEN 'CHALLENGE_MEME'
    ELSE category
END
WHERE category IN (
    'INFORMATION_TUTORIAL',
    'PERSONAL_BRANDING',
    'VENUE_PROMOTION',
    'ENTERTAINMENT'
);

ALTER TABLE projects
    ADD CONSTRAINT projects_category_check CHECK (
        category IS NULL OR category IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    );

ALTER TABLE benchmark_analyses
    DROP CONSTRAINT IF EXISTS benchmark_analyses_video_type_guess_check;

UPDATE benchmark_analyses
SET video_type_guess = CASE video_type_guess
    WHEN 'INFORMATION_TUTORIAL' THEN 'INFORMATION'
    WHEN 'PERSONAL_BRANDING' THEN 'SELF_NARRATIVE'
    WHEN 'VENUE_PROMOTION' THEN 'PRODUCT_PROMOTION'
    WHEN 'ENTERTAINMENT' THEN 'CHALLENGE_MEME'
    ELSE video_type_guess
END
WHERE video_type_guess IN (
    'INFORMATION_TUTORIAL',
    'PERSONAL_BRANDING',
    'VENUE_PROMOTION',
    'ENTERTAINMENT'
);

ALTER TABLE benchmark_analyses
    ADD CONSTRAINT benchmark_analyses_video_type_guess_check CHECK (
        video_type_guess IS NULL OR video_type_guess IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    );

ALTER TABLE intake_submissions
    DROP CONSTRAINT IF EXISTS intake_submissions_category_check;

UPDATE intake_submissions
SET category = CASE category
    WHEN 'INFORMATION_TUTORIAL' THEN 'INFORMATION'
    WHEN 'PERSONAL_BRANDING' THEN 'SELF_NARRATIVE'
    WHEN 'VENUE_PROMOTION' THEN 'PRODUCT_PROMOTION'
    WHEN 'ENTERTAINMENT' THEN 'CHALLENGE_MEME'
    ELSE category
END
WHERE category IN (
    'INFORMATION_TUTORIAL',
    'PERSONAL_BRANDING',
    'VENUE_PROMOTION',
    'ENTERTAINMENT'
);

ALTER TABLE intake_submissions
    ADD CONSTRAINT intake_submissions_category_check CHECK (
        category IN (
            'PRODUCT_PROMOTION',
            'INFORMATION',
            'REVIEW',
            'TUTORIAL',
            'VLOG',
            'SELF_NARRATIVE',
            'CHALLENGE_MEME',
            'INTERVIEW_TALK'
        )
    );
