ALTER TABLE projects
    DROP CONSTRAINT IF EXISTS projects_category_check;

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
