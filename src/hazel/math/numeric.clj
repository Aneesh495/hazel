(ns hazel.math.numeric
  "Small numerical contracts shared by probability algorithms.

  Every approximation takes finite binary64 inputs. Exact integer and rational
  algebra lives in hazel.math.linear and is deliberately kept separate.")

(defn fail
  ([message] (fail message {}))
  ([message data] (throw (ex-info message (assoc data :hazel/error true)))))

(defn finite? [x]
  (and (number? x) (Double/isFinite (double x))))

(defn finite! [label x]
  (when-not (finite? x) (fail "Expected finite number" {:field label :value x}))
  (double x))

(defn nonnegative! [label x]
  (let [v (finite! label x)]
    ;; An exact negative decimal or ratio can round to signed zero.
    ;; Check the input's sign before discarding its exact information.
    (when (neg? x) (fail "Expected nonnegative number" {:field label :value x}))
    v))

(defn positive! [label x]
  (let [v (finite! label x)]
    (when-not (pos? v) (fail "Expected positive number" {:field label :value x}))
    v))

(defn natural! [label x]
  (when-not (and (integer? x) (<= 0 x Long/MAX_VALUE))
    (fail "Expected nonnegative machine integer" {:field label :value x}))
  (long x))

(defn tolerance! [x]
  (let [x (positive! :tolerance x)]
    (when-not (< x 1) (fail "Tolerance must be below one" {:value x}))
    x))

(defn same-size! [xs ys]
  (when-not (= (count xs) (count ys))
    (fail "Dimension mismatch" {:left (count xs) :right (count ys)})))

(defn sum
  "Neumaier compensated sum, including mixed-magnitude and signed inputs."
  [xs]
  ;; Recover the low-order part lost by the addition. Neumaier's magnitude
  ;; branch also handles a new summand larger than the running total.
  (let [[s c] (reduce (fn [[s c] x]
                        (let [x (double x) t (+ s x)]
                          [t (+ c (if (>= (abs s) (abs x))
                                    (+ (- s t) x)
                                    (+ (- x t) s)))]))
                      [0.0 0.0] xs)]
    (let [result (+ s c)]
      ;; A finite sum can cross the binary64 range temporarily. Compensated
      ;; arithmetic then produces NaN, so recover using exact represented
      ;; double inputs rather than rescaling away a tiny signed residual.
      (if (or (finite? result) (not-every? finite? xs))
        result
        (.doubleValue
          ^java.math.BigDecimal
          (reduce (fn [^java.math.BigDecimal a x]
                    (.add a (java.math.BigDecimal. (double x))))
                  java.math.BigDecimal/ZERO xs))))))

(defn dot [xs ys]
  (same-size! xs ys)
  (let [products (mapv (fn [x y] (* (double x) (double y))) xs ys)
        result (sum products)]
    ;; Overflowed products may cancel and several underflowed products
    ;; may add to a representable subnormal. Recover from their exact
    ;; represented finite operands before rounding the total.
    (if (and (every? finite? xs) (every? finite? ys)
             (or (not-every? finite? products) (not (finite? result))
                 ;; Rounded normal products can cancel to zero although
                 ;; their exact residual is not zero.
                 (and (zero? result) (some pos? products) (some neg? products))
                 (some true? (map (fn [x y p]
                                    (and (not (zero? (double x)))
                                         (not (zero? (double y)))
                                         (< (abs p) Double/MIN_NORMAL)))
                                  xs ys products))))
      (.doubleValue ^java.math.BigDecimal
        (reduce (fn [^java.math.BigDecimal total [x y]]
                  (.add total (.multiply (java.math.BigDecimal. (double x))
                                         (java.math.BigDecimal. (double y)))))
                java.math.BigDecimal/ZERO (map vector xs ys)))
      result)))

(defn l1 [xs] (sum (map abs xs)))
(defn l2
  "Euclidean norm without unrepresentable coordinate squares."
  [xs]
  (let [xs (mapv double xs)
        scale (reduce max 0.0 (map abs xs))]
    ;; Repeated hypot calls round each subnormal intermediate, potentially
    ;; losing contributions that become representable in aggregate. Normalize
    ;; only this extreme domain and round after summing the scaled squares.
    (if (and (every? finite? xs) (pos? scale) (< scale Double/MIN_NORMAL))
      (* scale (Math/sqrt (sum (map (fn [x] (let [v (/ x scale)] (* v v))) xs))))
      (reduce (fn [norm x] (Math/hypot (double norm) (double x))) 0.0 xs))))
(defn distance [xs ys] (same-size! xs ys) (l1 (map - xs ys)))

(defn scale [a xs] (mapv #(* (double a) (double %)) xs))
(defn add [xs ys] (same-size! xs ys) (mapv + xs ys))
(defn axpy [a xs ys]
  (same-size! xs ys)
  (mapv (fn [x y]
          ;; Keep exact integer/rational arithmetic, but fuse represented
          ;; floating operands so an overflowing product may cancel.
          (if (and (some float? [a x y]) (every? finite? [a x y]))
            (Math/fma (double a) (double x) (double y))
            (+ (* a x) y)))
        xs ys))

(defn probability-vector!
  "Allows substochastic vectors only when requested. Does not normalize data."
  ([p] (probability-vector! p false))
  ([p substochastic?]
   (when-not (and (sequential? p) (seq p))
     (fail "Probability vector must be nonempty" {}))
   (let [p (mapv #(nonnegative! :probability %) p) mass (sum p)]
     (when (or (> mass (+ 1.0 1.0e-10))
               (and (not substochastic?) (> (abs (- mass 1.0)) 1.0e-10)))
       (fail "Invalid probability mass" {:mass mass :substochastic? substochastic?}))
     p)))

(defn normalize
  "Return probabilities and the normalizer. Zero evidence is an explicit error."
  [weights]
  (let [weights (mapv #(nonnegative! :weight %) weights)
        z (sum weights)]
    (when-not (and (finite? z) (pos? z))
      (fail "Cannot normalize zero or nonfinite mass" {:mass z}))
    ;; The reciprocal of a subnormal mass can overflow even though every ratio is finite.
    {:probabilities (mapv #(/ (double %) (double z)) weights) :normalizer z}))

(defn- shifted-log-mass [xs]
  (when (empty? xs) (fail "log-sum-exp needs at least one value" {}))
  (when (some #(or (Double/isNaN (double %)) (= ##Inf %)) xs)
    (fail "Invalid log weight" {}))
  (let [m (double (apply max xs))]
    (if (= m ##-Inf)
      {:maximum m :weights [] :mass 0.0}
      (let [weights (mapv #(Math/exp (- (double %) m)) xs)]
        {:maximum m :weights weights :mass (sum weights)}))))

(defn- shifted-log-increment [weights]
  ;; One shifted weight is exactly one. Sum the remaining weights
  ;; separately, so rounding 1+tail cannot erase a tiny log normalizer.
  (let [i (.indexOf ^java.util.List weights 1.0)
        tail (sum (concat (subvec weights 0 i) (subvec weights (inc i))))]
    (Math/log1p tail)))

(defn log-sum-exp [xs]
  (let [{:keys [maximum weights]} (shifted-log-mass xs)]
    (if (= maximum ##-Inf) ##-Inf (+ maximum (shifted-log-increment weights)))))

(defn log-normalize [log-weights]
  (let [{:keys [maximum weights mass]} (shifted-log-mass log-weights)]
    (when (= maximum ##-Inf) (fail "Every log weight is negative infinity" {}))
    ;; The absolute log normalizer can lose its small log-mass increment at
    ;; large offsets. Normalize the shifted weights before adding it back.
    {:probabilities (mapv #(/ (double %) mass) weights)
     :log-normalizer (+ maximum (shifted-log-increment weights))}))

(defn close?
  ([x y] (close? x y 1.0e-10 1.0e-8))
  ([x y atol rtol]
   (and (finite? x) (finite? y)
        (let [x (double x) y (double y)
              scale (max (abs x) (abs y))
              delta (abs (- x y))
              bound (+ atol (* rtol scale))]
          ;; Avoid infinity <= infinity when both the separation and the
          ;; tolerance exceed the binary64 range. Work in dimensionless units.
          (if (and (not (finite? delta)) (not (finite? bound))
                   (finite? atol) (finite? rtol) (pos? scale))
            (<= (abs (- (/ x scale) (/ y scale))) (+ (/ atol scale) rtol))
            (<= delta bound))))))

(defn clamp-probability [x]
  (when-not (and (finite? x) (<= -1.0e-10 x (+ 1.0 1.0e-10)))
    (fail "Probability outside rounding allowance" {:value x}))
  (max 0.0 (min 1.0 (double x))))

(defn- subnormal-grid-point [start end i last-index]
  ;; In the subnormal lattice each endpoint is an exact signed integer
  ;; number of minimum units. Interpolate with the integer index ratio,
  ;; not its separately rounded binary64 representation.
  (let [units (fn [value]
                (let [m (bigint (bit-and (Double/doubleToRawLongBits (double value))
                                        Long/MAX_VALUE))]
                  (if (neg? value) (- m) m)))
        numerator (+' (*' (units start) (- last-index i)) (*' (units end) i))
        magnitude (abs numerator)
        q (quot magnitude last-index)
        r (rem magnitude last-index)
        rounded (if (or (> (*' 2 r) last-index)
                        (and (= (*' 2 r) last-index) (odd? q)))
                  (inc q) q)]
    (* (if (neg? numerator) -1.0 1.0) (double rounded) Double/MIN_VALUE)))

(defn linspace [start end n]
  (let [start (finite! :start start) end (finite! :end end) n (natural! :n n)]
    (when (< n 2) (fail "linspace requires at least two points" {:n n}))
    (let [last-index (dec n) delta (- end start)
          ;; Splitting the endpoints before subtraction keeps the half-span
          ;; finite when opposite-sign endpoints have an unrepresentable span.
          midpoint (+ (* 0.5 start) (* 0.5 end))
          half-span (- (* 0.5 end) (* 0.5 start))]
      (mapv (fn [i]
              (cond (zero? i) start
                    (= i last-index) end
                    (and (<= (abs start) Double/MIN_NORMAL)
                         (<= (abs end) Double/MIN_NORMAL))
                    (subnormal-grid-point start end i last-index)
                    :else (let [t (/ i (double last-index))
                                v (if (finite? delta)
                                    (if (and (not (zero? delta)) (< (abs delta) Double/MIN_NORMAL))
                                      ;; Fused evaluation rounds the complete represented
                                      ;; subnormal interpolant rather than its tiny increment.
                                      (Math/fma (double delta) (double t) (double start))
                                      (+ start (* delta t)))
                                    (+ midpoint (* half-span (- (* 2.0 t) 1.0))))]
                            (max (min start end) (min (max start end) v)))))
            (range n)))))

(defn checked-result [label xs]
  (let [xs (vec xs)]
    (doseq [x xs] (finite! label x))
    xs))

(defn centered-pair-moments
  "Population variance and covariance of finite paired scalar coordinates.
   First anchor each represented coordinate, then center residuals. Empty
   pairs, mismatched dimensions or nonfinite intermediate/results are errors.
   Information lost in binary64 conversion cannot be recovered."
  [xs ys]
  (same-size! xs ys)
  (when (empty? xs) (fail "Expected at least one pair" {}))
  (let [xs (mapv #(finite! :x %) xs)
        ys (mapv #(finite! :y %) ys)
        ax (first xs) ay (first ys)
        dx (checked-result :residual (map #(- % ax) xs))
        dy (checked-result :residual (map #(- % ay) ys))
        n (double (count dx))
        mx (/ (sum dx) n) my (/ (sum dy) n)
        cx (mapv #(- % mx) dx) cy (mapv #(- % my) dy)
        ;; Divide before summing to reduce avoidable overflow of the total.
        moment (fn [as bs]
                 (let [terms (mapv (fn [a b] (* (/ a n) b)) as bs)
                       tiny? (some true? (map (fn [a b term]
                                               (and (not (zero? a)) (not (zero? b))
                                                    (< (abs term) Double/MIN_NORMAL)))
                                             as bs terms))
                       result (if tiny?
                                (.doubleValue
                                  (.divide
                                    ^java.math.BigDecimal
                                    (reduce (fn [^java.math.BigDecimal total [a b]]
                                              (.add total (.multiply (java.math.BigDecimal. (double a))
                                                                     (java.math.BigDecimal. (double b)))))
                                            java.math.BigDecimal/ZERO (map vector as bs))
                                    (java.math.BigDecimal/valueOf (long n))
                                    java.math.MathContext/DECIMAL128))
                                (sum terms))]
                   (finite! :moment result)))]
    {:count (count xs)
     :variance-x (moment cx cx)
     :variance-y (moment cy cy)
     :covariance (moment cx cy)}))


(defn bounded-median-witness-range
  "All feasible doubled medians for multisets of n observations in [-3,3]
   with fixed integer first and second power sums. Returns extrema and
   attaining sorted witnesses, or nil when no compatible sample exists.
   This is a finite mathematical study, not a statistical inference rule."
  [n total squared]
  (when-not (and (integer? n) (<= 1 n 7) (integer? total) (integer? squared)
                 (<= (* -3 n) total (* 3 n)) (<= 0 squared (* 9 n)))
    (fail "Invalid bounded moment parameters" {}))
  (letfn [(samples [left lo remaining q]
            (if (zero? left)
              (if (and (zero? remaining) (zero? q)) [[]] [])
              (mapcat (fn [x]
                        (map #(into [x] %) (samples (dec left) x
                                                    (- remaining x) (- q (* x x)))))
                      (range lo 4))))
          (median2 [a] (+ (nth a (quot (dec n) 2)) (nth a (quot n 2))))]
    (let [matches (vec (samples n -3 total squared))]
      (when (seq matches)
        (let [ordered (sort-by median2 matches)
              lo (first ordered) hi (last ordered)]
          {:count (count matches)
           :minimum-median2 (median2 lo) :maximum-median2 (median2 hi)
           :minimum-witness lo :maximum-witness hi})))))


(defn finite-hinge-comparison
  "Exact hinge-sum comparison for equal-mass rational vectors. The difference
   sum((x-t)+)-sum((y-t)+) is affine between consecutive sample values,
   so every possible sign change is witnessed at a breakpoint. Synthetic
   finite algebra only; no distribution fit or real-world decision."
  [xs ys]
  (let [exact? #(or (integer? %) (ratio? %))]
    (when-not (and (sequential? xs) (sequential? ys) (<= 1 (count xs) 32)
                   (= (count xs) (count ys)) (every? exact? (concat xs ys))
                   (= (reduce +' 0 xs) (reduce +' 0 ys)))
      (fail "Expected equal-mass bounded exact vectors" {}))
    (let [hinge (fn [values t] (reduce +' 0 (map #(max 0 (-' % t)) values)))
          gaps (mapv (fn [t] [t (-' (hinge xs t) (hinge ys t))])
                     (sort (distinct (concat xs ys))))
          positive (first (filter #(pos? (second %)) gaps))
          negative (first (filter #(neg? (second %)) gaps))]
      {:relation (cond (and positive negative) :incomparable
                       positive :first-majorizes
                       negative :second-majorizes
                       :else :equal)
       :breakpoints gaps :positive-witness positive :negative-witness negative})))


(defn subset-monotonicity-witness
  "Exact finite integer set-function diagnostic. Edge monotonicity and
   nonnegative signed subset coefficients are independent reported facts.
   A negative coefficient is not by itself a monotonicity violation."
  [n values]
  (when-not (and (integer? n) (<= 0 n 8) (vector? values)
                 (= (bit-shift-left 1 n) (count values))
                 (every? integer? values))
    (fail "Expected bounded exact subset function" {}))
  (let [size (count values)
        bad-edge (first (for [s (range size) i (range n)
                              :when (not (bit-test s i))
                              :let [t (bit-set s i)]
                              :when (> (values s) (values t))]
                          [s t]))
        coefficients (reduce (fn [a i]
                               (mapv (fn [s]
                                       (if (bit-test s i)
                                         (-' (a s) (a (bit-clear s i)))
                                         (a s)))
                                     (range size)))
                             values (range n))
        negative (first (keep-indexed (fn [s v] (when (neg? v) [s v])) coefficients))]
    {:monotone? (nil? bad-edge) :violating-edge bad-edge
     :nonnegative? (nil? negative) :negative-coefficient negative}))
