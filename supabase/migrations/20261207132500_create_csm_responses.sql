-- Create table for ARTA Client Satisfaction Measurement (CSM) survey responses
CREATE TABLE IF NOT EXISTS public.csm_responses (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  control_no text,
  client_type text NOT NULL,
  survey_date date,
  sex text,
  age integer,
  region_of_residence text,
  service_availed text,
  cc1 text NOT NULL,
  cc2 text,
  cc3 text,
  sqd0 text NOT NULL,
  sqd1 text NOT NULL,
  sqd2 text NOT NULL,
  sqd3 text NOT NULL,
  sqd4 text NOT NULL,
  sqd5 text NOT NULL,
  sqd6 text NOT NULL,
  sqd7 text NOT NULL,
  sqd8 text NOT NULL,
  suggestions text,
  email text,
  contact_no text,
  created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.csm_responses ENABLE ROW LEVEL SECURITY;

-- Anyone (public applicants/clients) can submit a CSM survey response
CREATE POLICY "Allow public insert on csm_responses"
  ON public.csm_responses
  FOR INSERT
  TO anon, authenticated
  WITH CHECK (true);

-- Only active HR/Admin users can read submitted CSM responses
CREATE POLICY "Allow active admins to read csm_responses"
  ON public.csm_responses
  FOR SELECT
  TO authenticated
  USING (
    EXISTS (
      SELECT 1
      FROM public.admin_users
      WHERE admin_users.id = auth.uid()
        AND admin_users.is_active = true
    )
  );
