(ns hazel.polynomial-range-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.polynomial :as p]
            [hazel.math.probability :as probability]))

(deftest sparse-exact-unit-range
  (is (= {:bernstein [0N 1/2 0N] :bounds [0N 1/2]}
         (p/unit-range {[1] 1N [2] -1N})))
  (is (= {:bernstein [0N] :bounds [0N 0N]} (p/unit-range {})))
  (is (= [1/3 1/3] (:bounds (p/unit-range {[0] 1/3}))))
  (doseq [bad [{[0 1] 1} {[33] 1} {[-1] 1} {[0] 1.0} {0 1} []]]
    (is (thrown? clojure.lang.ExceptionInfo (p/unit-range bad))))
  (doseq [a (range -2 3) b (range -2 3) c (range -2 3)]
    (let [poly {[0] a [1] b [2] c}
          [lo hi] (:bounds (p/unit-range poly))
          prefixes [a (+ a b) (+ a b c)]]
      (is (<= (apply min prefixes) lo hi (apply max prefixes)))
      (doseq [i (range 9)]
        (is (<= lo (p/evaluate poly [(/ i 8)]) hi))))))


(deftest total-degree-exceeds-machine-range-with-valid-coordinate-exponents
  (let [m Long/MAX_VALUE
        result (p/multiply (p/monomial [m 0]) (p/monomial [0 2]))]
    (is (= {[m 2] 1N} result))
    (is (= (+' m 2) (p/degree result)))
    (is (= (+' m 1) (p/degree (p/derivative result 0))))
    (is (= (+' m m) (p/degree (p/monomial [m m]))))))

(deftest coordinate-exponent-overflow-is-explicit
  (let [m Long/MAX_VALUE]
    (is (= {[m] 1N} (p/multiply (p/monomial [(dec m)]) (p/monomial [1]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (p/multiply (p/monomial [m]) (p/monomial [1]))))
    (is (= {[m 1] 1N} (p/multiply (p/monomial [m 0]) (p/monomial [0 1]))))))

(deftest addition-preserves-single-variable-ring
  (let [a (p/monomial [2 0]) b (p/monomial [1 1]) c (p/monomial [1])]
    (is (= {[2 0] 1N [1 1] 1N} (p/add a b)))
    (is (= a (p/add a {})))
    (is (= c (p/add {} c)))
    (is (thrown? clojure.lang.ExceptionInfo (p/add a c)))
    (is (thrown? clojure.lang.ExceptionInfo (p/clean {[2 0] 1N [1] 2N})))
    (is (= {[2 0] 1N} (p/clean {[2 0] 1N [1] 0N})))
    (is (= {} (p/add a (p/scale -1 a))))))

(deftest exact-basis-order-independent-composition-oracle
  (letfn [(product [dimensions order]
            (if (zero? dimensions) [[]]
                (for [x (range (inc order))
                      tail (product (dec dimensions) order)]
                  (into [x] tail))))]
    (doseq [dimensions (range 1 6) order (range 6)]
      (let [expected (->> (product dimensions order)
                          (filter #(<= (reduce + %) order))
                          (sort-by #(vector (reduce + %) %)) vec)]
        (is (= expected (p/basis dimensions order))))))
  ;; A constant ring may have many formal variables but exactly one term.
  (is (= [(vec (repeat 10000 0))] (p/basis 10000 0))))


(deftest bounded-root-witness-reconstructs-integer-multisets
  (letfn [(samples [n lo]
            (if (zero? n) [[]] (for [x (range lo 6) xs (samples (dec n) x)] (into [x] xs))))
          (product-coefficients [roots]
            (reduce (fn [cs x] (mapv +' (conj cs 0) (into [0] (map #(*' (- x) %) cs)))) [1] roots))]
    (doseq [n (range 2 5) roots (samples n -5)]
      (is (= roots (p/bounded-integer-root-multiset (product-coefficients roots) 5))))
    (doseq [roots [[-9 -5 -1 7 8] [-8 -7 1 5 9] [0 0 0] [-3 -3 2 2]]]
      (is (= roots (p/bounded-integer-root-multiset (product-coefficients roots) 9))))
    (is (= [] (p/bounded-integer-root-multiset [1] 0)))
    (is (nil? (p/bounded-integer-root-multiset [1 0 1] 9)))
    (is (nil? (p/bounded-integer-root-multiset [1 -10] 9)))
    (is (nil? (p/bounded-integer-root-multiset [1 -1 -110] 9)))
    (is (thrown? clojure.lang.ExceptionInfo (p/bounded-integer-root-multiset [2 0] 9)))))

(deftest toeplitz-order-two-finite-exact-witness
  (letfn [(vectors [n]
            (if (zero? n) [[]]
                (for [tail (vectors (dec n)) a (range 1 5)] (conj tail a))))
          (adjacent-log-concave? [xs]
            (every? (fn [[a b c]] (>= (*' b b) (*' a c)))
                    (partition 3 1 xs)))]
    (let [samples (mapcat vectors (range 1 6))
          checked (mapv (fn [xs] [xs (p/toeplitz-shape-witness xs)]) samples)]
      (is (= 1364 (count checked)))
      (is (= 198 (count (filter (comp nil? second) checked))))
      (doseq [[xs witness] checked]
        (is (= (adjacent-log-concave? xs) (nil? witness)))
        (when witness
          (let [[[a b] [c d]] (:entries witness)
                [i j] (:rows witness) [k l] (:columns witness)]
            (is (= [[(xs (- k i)) (xs (- l i))]
                    [(xs (- k j)) (xs (- l j))]] (:entries witness)))
            (is (= (-' (*' a d) (*' b c)) (:determinant witness)))
            (is (neg? (:determinant witness)))))))
    (is (= {:rows [0 1] :columns [1 2] :entries [[2 6] [1 2]]
            :determinant -2}
           (p/toeplitz-shape-witness [1 2 6 5 6])))
    (is (nil? (p/toeplitz-shape-witness [1/3 2/3 1/3])))
    (is (nil? (p/toeplitz-shape-witness [Long/MAX_VALUE Long/MAX_VALUE Long/MAX_VALUE])))
    (doseq [bad [[] [1 0 1] [1 -1] [1.0] (vec (repeat 65 1))]]
      (is (thrown? clojure.lang.ExceptionInfo (p/toeplitz-shape-witness bad))))))

(deftest exact-open-interval-subdivision-accounting
  ;; Rootless positive quadratic, but two parent variations disappear after splitting.
  (is (= {:parent 2 :left 0 :right 0 :midpoint -5/2
          :midpoint-multiplicity 0 :combined 0 :slack 2}
         (p/interval-subdivision-variation [5 4 1] -4 -1)))
  ;; Double midpoint root counted exactly once, endpoints not counted.
  (is (= {:parent 2 :left 0 :right 0 :midpoint 0
          :midpoint-multiplicity 2 :combined 2 :slack 0}
         (p/interval-subdivision-variation [0 0 -1 0 1] -1 1)))
  (letfn [(samples [n lo]
            (if (zero? n) [[]]
                (for [r (range lo 3) xs (samples (dec n) r)] (into [r] xs))))
          (mul [cs ds]
            (let [n (+ (count cs) (count ds) -1)]
              (mapv (fn [k] (reduce +' 0N
                                (for [i (range (count cs))
                                      :let [j (- k i)] :when (<= 0 j (dec (count ds)))]
                                  (*' (cs i) (ds j))))) (range n))))]
    (doseq [rs (mapcat #(samples % -2) (range 3))
            q [nil -1 0 1] a (range -2 3) b (range (inc a) 3)]
      (let [linear (reduce mul [1] (mapv #(vector (- %) 1) rs))
            cs (if (nil? q) linear (mul linear [(+ (* q q) 1) (* -2 q) 1]))
            report (p/interval-subdivision-variation cs a b)
            actual (count (filter #(< a % b) rs))
            atmid (count (filter #(= (* 2 %) (+ a b)) rs))]
        (is (= atmid (:midpoint-multiplicity report)))
        (is (>= (:parent report) (:combined report) actual))
        (is (even? (:slack report)))
        (is (even? (- (:combined report) actual))))))
  (is (thrown? clojure.lang.ExceptionInfo (p/interval-subdivision-variation [0 0] -1 1)))
  (is (thrown? clojure.lang.ExceptionInfo (p/interval-subdivision-variation [1] 1 1))))


(deftest consecutive-sample-newton-exact-endpoint-census
  (letfn [(samples [n]
            (if (zero? n) [[]] (for [x (range -2 3) tail (samples (dec n))] (into [x] tail))))
          (lagrange [xs x]
            (reduce +' 0N
                    (for [i (range (count xs))]
                      (*' (xs i)
                          (reduce *' 1N
                                  (for [j (range (count xs)) :when (not= i j)]
                                    (/ (-' x j) (-' i j))))))))]
    (let [cases (for [n (range 2 7) xs (samples n)] xs)
          census (reduce
                  (fn [[total lower extreme maximum] xs]
                    (let [n (count xs)
                          {:keys [coefficients degree]} (p/finite-sample-newton xs)
                          before (p/evaluate-finite-sample-newton coefficients -1)
                          after (p/evaluate-finite-sample-newton coefficients n)]
                      (is (= (lagrange xs -1) before))
                      (is (= (lagrange xs n) after))
                      [(inc total) (+ lower (if (or (nil? degree) (< degree (dec n))) 1 0))
                       (+ extreme (if (or (> (max before (-' before)) 2) (> (max after (-' after)) 2)) 1 0))
                       (max maximum (max before (-' before)) (max after (-' after)))]))
                  [0 0 0 0] cases)]
      (is (= [19525 437 19350 126] census)))
    (let [{:keys [coefficients degree]} (p/finite-sample-newton [1 -1 -2 -2])]
      (is (= [1 -2 1 0] coefficients))
      (is (= 2 degree))
      (is (= -1 (p/evaluate-finite-sample-newton coefficients 4)))
      (is (= (lagrange [1 -1 -2 -2] 1/2)
             (p/evaluate-finite-sample-newton coefficients 1/2))))
    (is (nil? (:degree (p/finite-sample-newton [0 0]))))
    (is (= 0 (:degree (p/finite-sample-newton [2/3]))))
    (is (thrown? clojure.lang.ExceptionInfo (p/finite-sample-newton [])))
    (is (thrown? clojure.lang.ExceptionInfo (p/finite-sample-newton [1.0])))))


(deftest bernstein-ratio-recurrence-preserves-exact-coefficients
  (letfn [(literal [poly degree]
            (mapv (fn [k]
                    (reduce +' 0N
                            (for [i (range (inc k))]
                              (*' (get poly [i] 0N)
                                  (/ (probability/choose k i)
                                     (probability/choose degree i))))))
                  (range (inc degree))))]
    (doseq [degree (range 33) seed (range 4)]
      (let [poly (assoc (into {} (for [i (range degree)
                                      :when (not= 0 (mod (+ i seed) 3))]
                                  [[i] (/ (- (mod (+ (* i 7) seed) 19) 9) (inc (mod i 5)))]))
                        [degree] (inc seed))
            expected (literal poly degree)
            result (p/unit-range poly)]
        (is (= expected (:bernstein result)))
        (is (= [(apply min expected) (apply max expected)] (:bounds result)))))
    (let [poly (into {} (for [i (range 33)] [[i] (inc i)]))
          expected (literal poly 32)
          original probability/choose
          calls (atom 0)
          result (with-redefs [probability/choose (fn [& args] (swap! calls inc) (apply original args))]
                   (p/unit-range poly))]
      (is (= expected (:bernstein result)))
      (is (zero? @calls) (str "repeated binomial calculations: " @calls))
      (println "degree-32 Bernstein choose calls:" @calls))))
